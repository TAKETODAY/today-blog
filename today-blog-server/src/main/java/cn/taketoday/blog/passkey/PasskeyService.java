/*
 * Copyright 2017 - 2026 the original author or authors.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see [https://www.gnu.org/licenses/]
 */

package cn.taketoday.blog.passkey;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.webauthn4j.WebAuthnManager;
import com.webauthn4j.converter.util.ObjectConverter;
import com.webauthn4j.credential.CredentialRecordImpl;
import com.webauthn4j.data.AuthenticationData;
import com.webauthn4j.data.AuthenticationParameters;
import com.webauthn4j.data.PublicKeyCredentialParameters;
import com.webauthn4j.data.PublicKeyCredentialType;
import com.webauthn4j.data.RegistrationParameters;
import com.webauthn4j.data.attestation.authenticator.AAGUID;
import com.webauthn4j.data.attestation.authenticator.AttestedCredentialData;
import com.webauthn4j.data.attestation.authenticator.COSEKey;
import com.webauthn4j.data.attestation.statement.COSEAlgorithmIdentifier;
import com.webauthn4j.data.client.Origin;
import com.webauthn4j.data.client.challenge.DefaultChallenge;
import com.webauthn4j.server.ServerProperty;
import com.webauthn4j.util.exception.WebAuthnException;
import com.webauthn4j.verifier.attestation.statement.androidkey.AndroidKeyAttestationStatementVerifier;
import com.webauthn4j.verifier.attestation.statement.androidsafetynet.AndroidSafetyNetAttestationStatementVerifier;
import com.webauthn4j.verifier.attestation.statement.apple.AppleAnonymousAttestationStatementVerifier;
import com.webauthn4j.verifier.attestation.statement.none.NoneAttestationStatementVerifier;
import com.webauthn4j.verifier.attestation.statement.packed.PackedAttestationStatementVerifier;
import com.webauthn4j.verifier.attestation.statement.tpm.TPMAttestationStatementVerifier;
import com.webauthn4j.verifier.attestation.statement.u2f.FIDOU2FAttestationStatementVerifier;
import com.webauthn4j.verifier.attestation.trustworthiness.certpath.NullCertPathTrustworthinessVerifier;
import com.webauthn4j.verifier.attestation.trustworthiness.self.NullSelfAttestationTrustworthinessVerifier;

import org.jspecify.annotations.Nullable;

import java.security.KeyFactory;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.Signature;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import cn.taketoday.blog.config.LoginSessions;
import cn.taketoday.blog.model.Blogger;
import cn.taketoday.blog.problem.CommonProblems;
import cn.taketoday.blog.problem.ProblemException;
import cn.taketoday.blog.service.AccountProblems;
import cn.taketoday.blog.service.BloggerService;
import cn.taketoday.blog.util.PasswordEncoder;
import infra.beans.factory.annotation.Autowired;
import infra.dao.DuplicateKeyException;
import infra.session.Session;
import infra.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * 发起并验证博主专用的 WebAuthn 注册和可发现凭据登录。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/08
 */
@Service
public class PasskeyService {

  private static final Duration CHALLENGE_TTL = Duration.ofMinutes(2);

  private static final int MAX_RESPONSE_LENGTH = 64 * 1024;

  private static final JsonMapper jsonMapper = JsonMapper.builder().build();

  private static final SecureRandom random = new SecureRandom();

  private static final List<PublicKeyCredentialParameters> ALGORITHMS = List.of(
                  COSEAlgorithmIdentifier.ES256, COSEAlgorithmIdentifier.EdDSA, COSEAlgorithmIdentifier.ES384,
                  COSEAlgorithmIdentifier.ES512, COSEAlgorithmIdentifier.Ed448, COSEAlgorithmIdentifier.RS256,
                  COSEAlgorithmIdentifier.RS384, COSEAlgorithmIdentifier.RS512, COSEAlgorithmIdentifier.ML_DSA_44,
                  COSEAlgorithmIdentifier.ML_DSA_65, COSEAlgorithmIdentifier.ML_DSA_87).stream()
          .filter(PasskeyService::supportsAlgorithm)
          .map(algorithm -> new PublicKeyCredentialParameters(PublicKeyCredentialType.PUBLIC_KEY, algorithm))
          .toList();

  private final PasskeyRepository credentials;

  private final BloggerService bloggers;

  private final PasswordEncoder passwords;

  private final PasskeySettings settings;

  private final ObjectConverter converter = new ObjectConverter();

  private final WebAuthnManager webAuthn = new WebAuthnManager(
          List.of(new NoneAttestationStatementVerifier(), new PackedAttestationStatementVerifier(),
                  new FIDOU2FAttestationStatementVerifier(), new TPMAttestationStatementVerifier(),
                  new AndroidKeyAttestationStatementVerifier(), new AndroidSafetyNetAttestationStatementVerifier(),
                  new AppleAnonymousAttestationStatementVerifier()),
          new NullCertPathTrustworthinessVerifier(), new NullSelfAttestationTrustworthinessVerifier(), converter);

  private final Cache<String, Ceremony> assertions;

  private final Cache<String, Ceremony> registrations;

  private final Cache<String, Ceremony> confirmations;

  @Autowired
  public PasskeyService(PasskeySettings settings, PasskeyRepository credentials, BloggerService bloggers,
          PasswordEncoder passwords) {
    this(settings, credentials, bloggers, passwords, Ticker.systemTicker());
  }

  PasskeyService(PasskeySettings settings, PasskeyRepository credentials, BloggerService bloggers,
          PasswordEncoder passwords, Ticker ticker) {
    this.settings = settings;
    this.credentials = credentials;
    this.bloggers = bloggers;
    this.passwords = passwords;
    this.assertions = Caffeine.newBuilder().maximumSize(4096).expireAfterWrite(CHALLENGE_TTL).ticker(ticker).build();
    this.registrations = Caffeine.newBuilder().maximumSize(256).expireAfterWrite(CHALLENGE_TTL).ticker(ticker).build();
    this.confirmations = Caffeine.newBuilder().maximumSize(256).expireAfterWrite(CHALLENGE_TTL).ticker(ticker).build();
    // Check the counter against the current stored value under the repository's row lock.
    webAuthn.getAuthenticationDataVerifier().setMaliciousCounterValueHandler(authentication -> {
    });
  }

  boolean hasActivePasskeys() {
    Blogger blogger = bloggers.getBlogger();
    return blogger != null && blogger.getPasskeyAccountId() != null && credentials.hasActiveCredentials();
  }

  @Nullable String startLogin(Session session, String origin, PasskeySettings.Policy policy) {
    Blogger blogger = bloggers.getBlogger();
    return startAssertion(assertions, session, origin, policy, blogger, "");
  }

  public @Nullable String startConfirmation(Session session, String origin, String purpose) {
    return startAssertion(confirmations, session, origin, settings.current(), requireBlogger(session), purpose);
  }

  private @Nullable String startAssertion(Cache<String, Ceremony> cache, Session session, String origin,
          PasskeySettings.Policy policy, @Nullable Blogger blogger, String purpose) {
    if (!policy.permits(origin)) {
      throw new ProblemException(CommonProblems.INVALID_REQUEST);
    }
    byte[] handle = blogger == null ? null : blogger.getPasskeyAccountId();
    List<byte[]> allowed = handle == null ? List.of() : credentials.activeCredentialIds();
    if (handle == null || allowed.isEmpty()) {
      cache.invalidate(session.getId());
      return null;
    }
    Ceremony pending = start(cache, session, origin, handle, allowed, policy, purpose);
    return options(Map.of("challenge", encode(pending.challenge.getValue()), "rpId", policy.rpId(),
            "allowCredentials", allowed.stream().map(id -> Map.of("id", encode(id), "type", "public-key")).toList(),
            "userVerification", "required", "timeout", CHALLENGE_TTL.toMillis()));
  }

  Blogger finishLogin(Session session, String origin, String json) {
    return finishAssertion(assertions, session, origin, json, "");
  }

  public void assertPasskeyValid(Session session, String origin, String purpose, String json) {
    requireBlogger(session);
    finishAssertion(confirmations, session, origin, json, purpose);
  }

  private Blogger finishAssertion(Cache<String, Ceremony> cache, Session session, String origin, String json, String purpose) {
    ProblemException failure = new ProblemException(CommonProblems.INVALID_CREDENTIALS);
    Ceremony pending = consume(cache, session, origin, failure);
    if (!pending.purpose.equals(purpose)) {
      throw failure;
    }
    AuthenticationData response;
    try {
      response = webAuthn.parseAuthenticationResponseJSON(parseEnvelope(json).toString());
      validateClientContext(response.getCollectedClientDataBytes(), origin);
    }
    catch (WebAuthnException | JacksonException | IllegalArgumentException ex) {
      throw failure;
    }

    byte[] userHandle = response.getUserHandle();
    byte[] credentialId = response.getCredentialId();
    if (credentialId == null) {
      throw failure;
    }
    // WebAuthn permits an omitted user handle when allowCredentials is supplied.
    if (userHandle != null && !Arrays.equals(userHandle, pending.userHandle)) {
      throw failure;
    }
    PasskeyRepository.Credential credential = credentials.lookup(credentialId).orElseThrow(() -> failure);
    try {
      COSEKey key = converter.getCborMapper().readValue(credential.publicKeyCose(), COSEKey.class);
      if (key == null) {
        throw failure;
      }
      var attested = new AttestedCredentialData(AAGUID.ZERO, credential.id(), key);
      var record = new CredentialRecordImpl(null, true, credential.backupEligible(), credential.backedUp(),
              credential.signatureCount(), attested, null, null, null, null);
      webAuthn.verify(response, new AuthenticationParameters(serverProperty(pending), record, pending.allowedCredentials, true, true));
    }
    catch (WebAuthnException | JacksonException | IllegalArgumentException ex) {
      throw failure;
    }
    var authenticator = Objects.requireNonNull(response.getAuthenticatorData());
    Blogger current = bloggers.findCurrentAccount();
    if (current == null || !Arrays.equals(pending.userHandle, current.getPasskeyAccountId())
            || !pending.policy.equals(settings.current())
            || !credentials.recordUse(credentialId, authenticator.getSignCount(), authenticator.isFlagBS())) {
      throw failure;
    }
    return current;
  }

  String startRegistration(Session session, String origin, String password, PasskeySettings.Policy policy) {
    registrations.invalidate(session.getId());
    Blogger account = confirmPassword(session, password);
    byte[] handle = bloggers.getOrCreatePasskeyAccountId();
    Ceremony pending = start(registrations, session, origin, handle, List.of(), policy, "");
    return options(Map.of(
            "challenge", encode(pending.challenge.getValue()),
            "rp", Map.of("id", policy.rpId(), "name", "TODAY BLOG"),
            "user", Map.of("id", encode(handle), "name", account.getEmail(), "displayName", "TODAY BLOG"),
            "pubKeyCredParams", ALGORITHMS.stream()
                    .map(algorithm -> Map.of("type", "public-key", "alg", algorithm.getAlg().getValue())).toList(),
            "authenticatorSelection", Map.of("residentKey", "required", "requireResidentKey", true, "userVerification", "required"),
            "excludeCredentials", credentials.activeCredentialIds().stream()
                    .map(id -> Map.of("id", encode(id), "type", "public-key")).toList(),
            "extensions", Map.of("credProps", true),
            "attestation", "none",
            "timeout", CHALLENGE_TTL.toMillis()));
  }

  void finishRegistration(Session session, String origin, String name, String json) {
    ProblemException failure = new ProblemException(PasskeyProblems.VERIFICATION_FAILED);
    Ceremony pending = consume(registrations, session, origin, failure);
    Blogger account = requireBlogger(session);
    PasskeyRepository.Credential credential;
    try {
      ObjectNode envelope = parseEnvelope(json);
      var response = webAuthn.parseRegistrationResponseJSON(envelope.toString());
      validateClientContext(response.getCollectedClientDataBytes(), origin);
      webAuthn.verify(response, new RegistrationParameters(serverProperty(pending), ALGORITHMS, true, true));
      var extensions = response.getClientExtensions();
      if (extensions != null && extensions.getCredProps() != null && Boolean.FALSE.equals(extensions.getCredProps().getRk())) {
        throw failure;
      }
      var authenticator = Objects.requireNonNull(response.getAttestationObject()).getAuthenticatorData();
      var attested = Objects.requireNonNull(authenticator.getAttestedCredentialData());
      COSEKey key = attested.getCOSEKey();
      if (!Arrays.equals(attested.getCredentialId(), decode(envelope.path("id").asString()))
              || !key.hasPublicKey() || key.hasPrivateKey()) {
        throw failure;
      }
      byte[] publicKey = converter.getCborMapper().writeValueAsBytes(key);
      credential = new PasskeyRepository.Credential(attested.getCredentialId(), publicKey,
              authenticator.getSignCount(), authenticator.isFlagBE(), authenticator.isFlagBS());
    }
    catch (WebAuthnException | JacksonException | IllegalArgumentException ex) {
      throw failure;
    }
    if (!pending.policy.equals(settings.current()) || !Arrays.equals(pending.userHandle, account.getPasskeyAccountId())) {
      throw failure;
    }
    if (credentials.exists(credential.id())) {
      throw new ProblemException(PasskeyProblems.ALREADY_REGISTERED);
    }
    try {
      credentials.insert(name.strip(), credential);
    }
    catch (DuplicateKeyException ex) {
      throw new ProblemException(PasskeyProblems.ALREADY_REGISTERED);
    }
  }

  List<PasskeyRepository.Summary> list(Session session) {
    requireBlogger(session);
    return credentials.list();
  }

  void remove(Session session, long id, String password, boolean delete) {
    // Verifying the current password keeps a tested recovery method available even for the last Passkey.
    confirmPassword(session, password);
    boolean changed = delete ? credentials.deleteRevoked(id) : credentials.revoke(id);
    if (!changed) {
      throw new ProblemException(CommonProblems.NOT_FOUND);
    }
  }

  public Blogger confirmPassword(Session session, String password) {
    if (!LoginSessions.isBloggerAuthenticated(session)) {
      throw new ProblemException(CommonProblems.AUTH_REQUIRED);
    }
    Blogger blogger = bloggers.findCurrentAccount();
    if (blogger == null) {
      throw new ProblemException(CommonProblems.AUTH_REQUIRED);
    }
    if (blogger.getPasswd() == null || blogger.getPasswd().isBlank() || blogger.getEmail() == null || blogger.getEmail().isBlank()) {
      throw new ProblemException(PasskeyProblems.PASSWORD_REQUIRED);
    }
    if (!passwords.matches(password, blogger.getPasswd())) {
      throw new ProblemException(AccountProblems.PASSWORD_INVALID);
    }
    return blogger;
  }

  private Blogger requireBlogger(Session session) {
    if (!LoginSessions.isBloggerAuthenticated(session)) {
      throw new ProblemException(CommonProblems.AUTH_REQUIRED);
    }
    Blogger blogger = bloggers.getBlogger();
    if (blogger == null) {
      throw new ProblemException(CommonProblems.NOT_FOUND);
    }
    return blogger;
  }

  private Ceremony start(Cache<String, Ceremony> cache, Session session, String origin, byte[] userHandle,
          List<byte[]> allowedCredentials, PasskeySettings.Policy policy, String purpose) {
    if (!policy.permits(origin)) {
      throw new ProblemException(CommonProblems.INVALID_REQUEST);
    }
    byte[] bytes = new byte[32];
    random.nextBytes(bytes);
    Ceremony pending = new Ceremony(origin, LoginSessions.isBloggerAuthenticated(session), userHandle,
            new DefaultChallenge(bytes), allowedCredentials, policy, purpose);
    cache.put(session.getId(), pending);
    return pending;
  }

  private ServerProperty serverProperty(Ceremony pending) {
    return ServerProperty.builder().origin(Origin.create(pending.origin)).rpId(pending.policy.rpId())
            .challenge(pending.challenge).build();
  }

  private static boolean supportsAlgorithm(COSEAlgorithmIdentifier algorithm) {
    String name = algorithm.toSignatureAlgorithm().getJcaName();
    try {
      Signature.getInstance(name);
      if (name.startsWith("ML-DSA")) {
        KeyFactory.getInstance(name);
      }
      return true;
    }
    catch (NoSuchAlgorithmException ex) {
      return false;
    }
  }

  private static String options(Map<String, ?> publicKey) {
    return jsonMapper.writeValueAsString(Map.of("publicKey", publicKey));
  }

  private Ceremony consume(Cache<String, Ceremony> cache, Session session, String origin, ProblemException failure) {
    Ceremony pending = cache.asMap().remove(session.getId());
    if (pending == null || !pending.origin.equals(origin) || !pending.policy.equals(settings.current())
            || pending.bloggerAuthenticated != LoginSessions.isBloggerAuthenticated(session)) {
      throw failure;
    }
    return pending;
  }

  private static ObjectNode parseEnvelope(String json) {
    if (json.length() > MAX_RESPONSE_LENGTH) {
      throw new IllegalArgumentException("WebAuthn response too large");
    }
    if (!(jsonMapper.readTree(json) instanceof ObjectNode envelope) || !"public-key".equals(envelope.path("type").asString())
            || !envelope.path("response").isObject() || !envelope.path("id").isString()) {
      throw new IllegalArgumentException("Invalid WebAuthn credential");
    }
    byte[] id = decode(envelope.path("id").asString());
    var rawId = envelope.path("rawId");
    if (id.length == 0 || id.length > 1023
            || (!rawId.isMissingNode() && (!rawId.isString() || !Arrays.equals(id, decode(rawId.asString()))))) {
      throw new IllegalArgumentException("Invalid WebAuthn credential ID");
    }
    // Older clients send only the base64url ID; WebAuthn4J reads rawId.
    envelope.put("rawId", encode(id));
    return envelope;
  }

  private static void validateClientContext(byte @Nullable [] clientDataBytes, String origin) {
    if (clientDataBytes == null) {
      throw new IllegalArgumentException("Missing WebAuthn client data");
    }
    var clientData = jsonMapper.readTree(clientDataBytes);
    var crossOrigin = clientData.path("crossOrigin");
    if (!origin.equals(clientData.path("origin").asString()) || clientData.has("topOrigin")
            || (!crossOrigin.isMissingNode() && (!crossOrigin.isBoolean() || crossOrigin.asBoolean()))) {
      throw new IllegalArgumentException("WebAuthn origin context mismatch");
    }
  }

  private static byte[] decode(String value) {
    return Base64.getUrlDecoder().decode(value);
  }

  private static String encode(byte[] value) {
    return Base64.getUrlEncoder().withoutPadding().encodeToString(value);
  }

  private record Ceremony(String origin, boolean bloggerAuthenticated, byte[] userHandle, DefaultChallenge challenge,
          List<byte[]> allowedCredentials, PasskeySettings.Policy policy, String purpose) {
  }
}
