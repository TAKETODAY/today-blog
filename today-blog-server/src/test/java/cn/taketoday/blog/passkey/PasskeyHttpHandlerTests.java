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
 * along with this program. If not, see [https://www.gnu.org/licenses/]
 */

package cn.taketoday.blog.passkey;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.ServerSocket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import cn.taketoday.blog.config.LoginSessions;
import cn.taketoday.blog.mail.Mail;
import cn.taketoday.blog.mail.MailStatus;
import cn.taketoday.blog.model.Blogger;
import cn.taketoday.blog.problem.ProblemException;
import cn.taketoday.blog.service.BloggerService;
import cn.taketoday.blog.setting.SecretSettingsCipher;
import cn.taketoday.blog.setting.SettingEntity;
import cn.taketoday.blog.setting.SettingService;
import cn.taketoday.blog.util.PasswordEncoder;
import cn.taketoday.blog.web.WebAPITest;
import infra.beans.factory.annotation.Autowired;
import infra.http.HttpHeaders;
import infra.http.MediaType;
import infra.persistence.EntityManager;
import infra.session.Session;
import infra.session.SessionRepository;
import infra.test.annotation.DirtiesContext;
import infra.test.context.DynamicPropertyRegistry;
import infra.test.context.DynamicPropertySource;
import infra.test.context.transaction.AfterTransaction;
import infra.test.web.mock.assertj.MockMvcTester;
import infra.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import static infra.session.SessionIdResolver.HEADER_AUTHENTICATION_INFO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 验证博主账号、密码回退及 WebAuthn HTTP 边界。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/08
 */
@WebAPITest
@DirtiesContext
@Transactional
class PasskeyHttpHandlerTests {

  private static final String BASE = "/api/auth/passkeys";

  private static final String ORIGIN = "http://localhost:8080";

  private static final String SECRET_SETTING = "mail.smtp.password";

  private static final String REVEAL_ENDPOINT = "/api/console/settings/secret/reveal";

  private static final List<String> SETTING_NAMES = List.of(
          PasskeySettings.ENABLED, PasskeySettings.RELYING_PARTY_ID, PasskeySettings.ORIGINS, PasskeySettings.REVISION);

  @TempDir
  static Path testDirectory;

  private static Path secretKeyFile;

  private static int databasePort;

  @BeforeAll
  static void prepareFixtures() throws Exception {
    try (var socket = new ServerSocket(0)) {
      databasePort = socket.getLocalPort();
    }
    secretKeyFile = testDirectory.toRealPath().resolve("settings.keys");
    Files.createFile(secretKeyFile, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
    Files.writeString(secretKeyFile, "active=test\nkey.test=" + Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[32]) + "\n");
  }

  @DynamicPropertySource
  static void testProperties(DynamicPropertyRegistry registry) {
    registry.add("settings.secret.key-file", () -> secretKeyFile.toString());
    // 单独的密钥配置会创建独立的应用上下文，数据库也须使用独立的端口和目录。
    registry.add("mariadb4j.port", () -> databasePort);
    // macOS 上默认临时目录可能使 Unix 套接字路径超长。
    registry.add("mariadb4j.socket", () -> "/tmp/blog-passkey-" + databasePort + ".sock");
    registry.add("mariadb4j.base-dir", () -> testDirectory.resolve("db").toString());
    registry.add("mariadb4j.data-dir", () -> testDirectory.resolve("db-data").toString());
    registry.add("mariadb4j.tmp-dir", () -> testDirectory.resolve("db-tmp").toString());
    registry.add("datasource.url", () -> "jdbc:mysql://localhost:" + databasePort + "/today?useSSL=false&serverTimezone=UTC");
  }

  @Autowired
  MockMvcTester mvc;

  @Autowired
  SessionRepository sessions;

  @Autowired
  EntityManager entities;

  @Autowired
  PasswordEncoder encoder;

  @Autowired
  PasskeyRepository credentials;

  @Autowired
  BloggerService bloggers;

  @Autowired
  PasskeySettings settings;

  @Autowired
  SettingService settingService;

  private Map<String, String> originalSettings;

  private int bloggerId;

  @BeforeEach
  void configureSiteBlogger() {
    originalSettings = new HashMap<>();
    var snapshot = settingService.getSettingsMap();
    for (String name : SETTING_NAMES) {
      originalSettings.put(name, snapshot.get(name));
    }
    settings.save(true, "localhost", ORIGIN);
    Blogger blogger = bloggers.getBlogger();
    blogger.setName("Passkey owner");
    blogger.setEmail("passkey@example.test");
    blogger.setPasswd(encoder.encode("backup password"));
    entities.updateById(blogger);
    bloggerId = blogger.getId();
  }

  @AfterTransaction
  void restoreSettings() {
    var nonNullSettings = new HashMap<String, String>();
    originalSettings.forEach((name, value) -> {
      if (value == null) {
        settingService.restoreDefault(name, settingService.getSettingValue(name), null);
      }
      else {
        nonNullSettings.put(name, value);
      }
    });
    settingService.update(nonNullSettings);
  }

  @Test
  void persistsPasskeySettingsAndAppliesChangesImmediately() {
    settings.save(false, "", "");
    var anonymous = sessions.retrieveSession("anonymous-settings");
    mvc.get().uri(BASE + "/settings").header(HEADER_AUTHENTICATION_INFO, anonymous.getId())
            .assertThat().hasStatus(401);

    String owner = bloggerSession("passkey-settings");
    mvc.get().uri(BASE + "/settings").header(HEADER_AUTHENTICATION_INFO, owner)
            .assertThat().hasStatusOk().bodyJson().extractingPath("$.enabled").isEqualTo(false);
    var key = mvc.post().uri("/api/console/api-keys").header(HEADER_AUTHENTICATION_INFO, owner)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"settings-boundary\",\"scopes\":[\"article:read\"]}").exchange();
    String apiKey = JsonMapper.builder().build().readTree(key.getResponse().getContentAsByteArray()).path("value").asString();
    mvc.get().uri(BASE + "/settings").header("X-API-Key", apiKey).assertThat().hasStatus(404);
    for (String id : SETTING_NAMES) {
      mvc.put().uri("/api/console/settings").header(HEADER_AUTHENTICATION_INFO, owner)
              .contentType(MediaType.APPLICATION_JSON).content("{\"id\":\"%s\",\"value\":\"\"}".formatted(id))
              .assertThat().hasStatus(400);
    }

    putSettings(owner, true, "localhost", ORIGIN, "wrong password").assertThat().hasStatus(400);
    putSettings(owner, true, "localhost", "http://example.org", "backup password").assertThat().hasStatus(400);
    assertThat(settings.current().enabled()).isFalse();
    putSettings(owner, true, "localhost", ORIGIN, "backup password").assertThat().hasStatusOk().bodyJson()
            .extractingPath("$.origins").isEqualTo(ORIGIN);
    mvc.get().uri(BASE + "/status").assertThat().hasStatusOk().bodyJson().extractingPath("$.enabled").isEqualTo(true);
    assertThat(settingService.publicSettings()).doesNotContainKeys(SETTING_NAMES.toArray(String[]::new));
    assertThat(settingService.getSettingValue(PasskeySettings.ENABLED)).isEqualTo("true");
    assertThat(settingService.getSettingValue(PasskeySettings.RELYING_PARTY_ID)).isEqualTo("localhost");
    assertThat(settingService.getSettingValue(PasskeySettings.ORIGINS)).isEqualTo(ORIGIN);
    String revision = settingService.getSettingValue(PasskeySettings.REVISION);
    assertThat(revision).isNotBlank();

    putSettings(owner, false, "localhost", ORIGIN, "backup password").assertThat().hasStatusOk();
    assertThat(settings.current().revision()).isNotBlank().isNotEqualTo(revision);
    mvc.post().uri(BASE + "/login/options").header("Origin", ORIGIN).assertThat().hasStatus(404);
    mvc.get().uri(BASE + "/settings").header(HEADER_AUTHENTICATION_INFO, owner)
            .assertThat().hasStatusOk().bodyJson().extractingPath("$.rpId").isEqualTo("localhost");
  }

  private MockMvcTester.MockMvcRequestBuilder putSettings(String owner, boolean enabled, String rpId, String origins, String password) {
    return mvc.put().uri(BASE + "/settings").header(HEADER_AUTHENTICATION_INFO, owner)
            .contentType(MediaType.APPLICATION_JSON).content(JsonMapper.builder().build().writeValueAsString(
                    Map.of("enabled", enabled, "rpId", rpId, "origins", origins, "password", password)));
  }

  @Test
  void passwordCreatesBloggerOnlySessionAndLogoutInvalidatesIt() {
    var login = mvc.post().uri("/api/auth").queryParam("v2", "").header(HEADER_AUTHENTICATION_INFO, "password-old")
            .header("User-Agent", "Test browser")
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                    {"email":"passkey@example.test","password":"backup password"}
                    """).exchange();
    assertThat(login).hasStatusOk().bodyJson().extractingPath("$.email").isEqualTo("passkey@example.test");
    assertThat(new String(login.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8))
            .doesNotContain("\"blogger\"", "\"bloggerAccount\"");
    String token = login.getResponse().getHeader(HEADER_AUTHENTICATION_INFO);
    assertThat(token).isNotBlank().isNotEqualTo("password-old");
    var session = sessions.retrieveSession(token);
    assertThat(LoginSessions.isBloggerAuthenticated(session)).isTrue();
    assertThat(session.getAttribute("userInfo")).isNull();
    assertThat(loginMails()).singleElement().satisfies(mail -> {
      assertThat(mail.getStatus()).isEqualTo(MailStatus.PENDING);
      assertThat(mail.getContent()).contains("登录方式：密码", "Test browser", "登录时间（UTC）", "来源 IP：")
              .doesNotContain(token, "backup password");
    });

    mvc.get().uri("/api/console/sessions").header(HEADER_AUTHENTICATION_INFO, token)
            .assertThat().hasStatusOk().bodyJson().extractingPath("$[0].method").isEqualTo("password");
    mvc.get().uri("/api/console/sessions").header(HEADER_AUTHENTICATION_INFO, token)
            .assertThat().hasStatusOk().bodyJson().extractingPath("$[0].userAgent").isEqualTo("Test browser");

    mvc.get().uri("/api/auth").header(HEADER_AUTHENTICATION_INFO, token)
            .assertThat().hasStatusOk().bodyJson().extractingPath("$.email").isEqualTo("passkey@example.test");
    mvc.put().uri("/api/auth").header(HEADER_AUTHENTICATION_INFO, token)
            .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Updated blogger\"}")
            .assertThat().hasStatusOk().bodyJson().extractingPath("$.name").isEqualTo("Updated blogger");
    assertThat(entities.findById(Blogger.class, bloggerId).getName()).isEqualTo("Updated blogger");
    mvc.get().uri(BASE).header(HEADER_AUTHENTICATION_INFO, token).assertThat().hasStatusOk();
    mvc.delete().uri("/api/auth").header(HEADER_AUTHENTICATION_INFO, token).assertThat().hasStatusOk();
    assertThat(session.isExpired()).isTrue();
    assertThat(loginMails()).hasSize(1);
  }

  @Test
  void managesBrowserSessionsWithoutRefreshingOtherDevices() throws Exception {
    String current = bloggerSession("session-management-current");
    String other = bloggerSession("session-management-other");
    var otherSession = sessions.retrieveSession(other);
    var lastAccess = otherSession.getLastAccessTime();
    var anonymous = sessions.retrieveSession("session-management-anonymous");
    String endpoint = "/api/console/sessions";
    try {
      var response = mvc.get().uri(endpoint).header(HEADER_AUTHENTICATION_INFO, current).exchange();
      assertThat(response).hasStatusOk();
      var rows = JsonMapper.builder().build().readTree(response.getResponse().getContentAsByteArray());
      assertThat(rows.get(0).path("current").asBoolean()).isTrue();
      assertThat(otherSession.getLastAccessTime()).isEqualTo(lastAccess);
      String otherId = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
              .digest(other.getBytes(StandardCharsets.UTF_8)));
      assertThat(rows.toString()).contains(otherId).doesNotContain(current, other, anonymous.getId());
      mvc.delete().uri(endpoint + "/" + rows.get(0).path("id").asString())
              .header(HEADER_AUTHENTICATION_INFO, current).assertThat().hasStatus(400);
      mvc.delete().uri(endpoint + "/" + otherId).header(HEADER_AUTHENTICATION_INFO, current)
              .assertThat().hasStatus(204);
      assertThat(otherSession.isExpired()).isTrue();
      mvc.get().uri("/api/auth").header(HEADER_AUTHENTICATION_INFO, other).assertThat().hasStatus(204);
      mvc.get().uri(endpoint).header(HEADER_AUTHENTICATION_INFO, anonymous.getId()).assertThat().hasStatus(401);
      mvc.delete().uri(endpoint).header(HEADER_AUTHENTICATION_INFO, anonymous.getId()).assertThat().hasStatus(401);
      mvc.delete().uri(endpoint + "/" + rows.get(0).path("id").asString())
              .header(HEADER_AUTHENTICATION_INFO, anonymous.getId()).assertThat().hasStatus(401);
      var another = sessions.retrieveSession(bloggerSession("session-management-another"));
      mvc.delete().uri(endpoint).header(HEADER_AUTHENTICATION_INFO, current).assertThat().hasStatus(204);
      assertThat(another.isExpired()).isTrue();
      assertThat(anonymous.isExpired()).isFalse();
      mvc.get().uri("/api/auth").header(HEADER_AUTHENTICATION_INFO, current).assertThat().hasStatusOk();
    }
    finally {
      sessions.retrieveSession(current).invalidate();
      otherSession.invalidate();
      anonymous.invalidate();
    }
  }

  @Test
  void rejectsOrdinaryUserPasswordAndTreatsLegacySessionsAsAnonymous() {
    var session = sessions.retrieveSession("ordinary-password");
    session.setAttribute("userInfo", 123L);
    var login = mvc.post().uri("/api/auth").queryParam("v2", "")
            .header(HEADER_AUTHENTICATION_INFO, session.getId()).contentType(MediaType.APPLICATION_JSON)
            .content("""
                    {"email":"ordinary@example.test","password":"ordinary password"}
                    """).exchange();
    assertThat(login).hasStatus(401).bodyJson().extractingPath("$.code").isEqualTo("auth.invalid_credentials");
    assertThat(login.getResponse().getHeader(HEADER_AUTHENTICATION_INFO)).isNull();
    assertThat(loginMails()).isEmpty();

    mvc.get().uri("/api/auth").header(HEADER_AUTHENTICATION_INFO, session.getId()).assertThat().hasStatus(204);
    mvc.get().uri(BASE).header(HEADER_AUTHENTICATION_INFO, session.getId()).assertThat().hasStatus(401);
    assertThat(session.isExpired()).isFalse();

    var legacyBlogger = sessions.retrieveSession("legacy-blogger");
    legacyBlogger.setAttribute("bloggerInfo", new Blogger(bloggerId));
    mvc.get().uri("/api/auth").header(HEADER_AUTHENTICATION_INFO, legacyBlogger.getId()).assertThat().hasStatus(204);
    mvc.get().uri(BASE).header(HEADER_AUTHENTICATION_INFO, legacyBlogger.getId()).assertThat().hasStatus(401);
    assertThat(legacyBlogger.isExpired()).isFalse();
  }

  @Test
  void advertisesOnlyActivePasskeysForLoginAndKeepsRegistrationEnabled() {
    mvc.get().uri(BASE + "/status").assertThat().hasStatusOk().bodyJson()
            .extractingPath("$.loginAvailable").isEqualTo(false);
    bloggers.getOrCreatePasskeyAccountId();
    credentials.insert("Revoked key", new PasskeyRepository.Credential(new byte[] { 1 }, new byte[] { 1 }, 0, false, false));
    credentials.insert("Remaining key", new PasskeyRepository.Credential(new byte[] { 2 }, new byte[] { 1 }, 0, false, false));
    var keys = credentials.list();
    String owner = bloggerSession("revoke-owner");
    mvc.post().uri(BASE + "/" + keys.get(1).id() + "/revoke").header("Origin", ORIGIN)
            .header(HEADER_AUTHENTICATION_INFO, owner).contentType(MediaType.APPLICATION_JSON)
            .content("{\"password\":\"backup password\"}").assertThat().hasStatus(204);

    mvc.get().uri(BASE + "/status").assertThat().hasStatusOk().bodyJson()
            .extractingPath("$.loginAvailable").isEqualTo(true);
    var options = mvc.post().uri(BASE + "/login/options").header("Origin", ORIGIN).exchange();
    assertThat(options).hasStatusOk();
    var allowed = JsonMapper.builder().build().readTree(options.getResponse().getContentAsByteArray())
            .path("publicKey").path("allowCredentials");
    assertThat(allowed.size()).isEqualTo(1);
    assertThat(allowed.path(0).path("id").asString()).isEqualTo("Ag");

    mvc.post().uri(BASE + "/" + keys.get(0).id() + "/revoke").header("Origin", ORIGIN)
            .header(HEADER_AUTHENTICATION_INFO, owner).contentType(MediaType.APPLICATION_JSON)
            .content("{\"password\":\"backup password\"}").assertThat().hasStatus(204);
    var status = mvc.get().uri(BASE + "/status").exchange();
    assertThat(status).hasStatusOk().bodyJson().extractingPath("$.enabled").isEqualTo(true);
    assertThat(status).bodyJson().extractingPath("$.loginAvailable").isEqualTo(false);
    mvc.post().uri(BASE + "/login/options").header("Origin", ORIGIN).assertThat().hasStatus(204);
  }

  @Test
  void requiresTrustedOriginBloggerSessionAndFreshPassword() {
    bloggers.getOrCreatePasskeyAccountId();
    credentials.insert("Active key", new PasskeyRepository.Credential(new byte[] { 1 }, new byte[] { 1 }, 0, false, false));
    mvc.post().uri(BASE + "/login/options").header("Origin", "https://other.example.test")
            .assertThat().hasStatus(400);
    mvc.post().uri(BASE + "/login/options").header("Origin", ORIGIN)
            .assertThat().hasStatusOk().bodyJson().extractingPath("$.publicKey.userVerification").isEqualTo("required");

    var ordinary = sessions.retrieveSession("ordinary-passkey");
    mvc.post().uri(BASE + "/registration/options").header("Origin", ORIGIN)
            .header(HEADER_AUTHENTICATION_INFO, ordinary.getId()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"password\":\"backup password\"}").assertThat().hasStatus(401);

    var blogger = sessions.retrieveSession("blogger-passkey");
    blogger.setAttribute(LoginSessions.BLOGGER_AUTHENTICATED, Boolean.TRUE);
    mvc.post().uri(BASE + "/registration/options").header("Origin", ORIGIN)
            .header(HEADER_AUTHENTICATION_INFO, blogger.getId()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"password\":\"wrong password\"}").assertThat().hasStatus(400);

    var options = mvc.post().uri(BASE + "/registration/options").header("Origin", ORIGIN)
            .header(HEADER_AUTHENTICATION_INFO, blogger.getId()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"password\":\"backup password\"}").exchange();
    assertThat(options).hasStatusOk().bodyJson()
            .extractingPath("$.publicKey.authenticatorSelection.residentKey").isEqualTo("required");
    assertThat(options).bodyJson().extractingPath("$.publicKey.user.name").isEqualTo("passkey@example.test");
    var handle = bloggers.getOrCreatePasskeyAccountId();
    assertThat(options).bodyJson().extractingPath("$.publicKey.user.id")
            .isEqualTo(Base64.getUrlEncoder().withoutPadding().encodeToString(handle));
    assertThat(handle).hasSize(32);
    assertThat(bloggers.getBlogger().getPasskeyAccountId()).isEqualTo(handle);
  }

  @Test
  void bloggerApiKeyWorksIndependentlyButCannotManagePasskeys() {
    var key = mvc.post().uri("/api/console/api-keys").header(HEADER_AUTHENTICATION_INFO, bloggerSession("key-owner"))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"automation\",\"scopes\":[\"article:read\"]}").exchange();
    assertThat(key).hasStatus(201);
    var json = JsonMapper.builder().build().readTree(key.getResponse().getContentAsByteArray());
    assertThat(json.path("apiKey").has("bloggerId")).isFalse();
    String token = json.path("value").asString();
    mvc.get().uri("/api/console/articles").header("X-API-Key", token).assertThat().hasStatusOk();
    mvc.get().uri(BASE).header("X-API-Key", token).assertThat().hasStatus(404);
  }

  @Test
  void deletedBloggerCannotSignInOrUseExistingSession() {
    String session = bloggerSession("deleted-blogger");
    entities.delete(Blogger.class, bloggerId);
    mvc.get().uri(BASE).header(HEADER_AUTHENTICATION_INFO, session).assertThat().hasStatus(401);
    mvc.post().uri("/api/auth").queryParam("v2", "").contentType(MediaType.APPLICATION_JSON)
            .content("{\"email\":\"passkey@example.test\",\"password\":\"backup password\"}")
            .assertThat().hasStatus(401);
  }

  @Test
  void countersAllowSyncedCredentialsAndRevocationWinsOverUsage() {
    byte[] credential = { 3, 7, 9 };
    byte[] synced = { 3, 7, 10 };
    credentials.insert("Security key", new PasskeyRepository.Credential(credential, new byte[] { 1 }, 8, false, false));
    credentials.insert("Synced key", new PasskeyRepository.Credential(synced, new byte[] { 1 }, 8, true, false));
    var summaries = credentials.list();
    assertThat(summaries).extracting(PasskeyRepository.Summary::name).containsExactly("Synced key", "Security key");
    long id = summaries.get(1).id();
    assertThat(credentials.recordUse(credential, 8, false)).isFalse();
    assertThat(credentials.recordUse(credential, 9, false)).isTrue();
    assertThat(credentials.recordUse(synced, 7, true)).isTrue();
    assertThat(credentials.lookup(synced)).get().satisfies(stored -> {
      assertThat(stored.signatureCount()).isEqualTo(8);
      assertThat(stored.backedUp()).isTrue();
    });
    assertThat(credentials.deleteRevoked(id)).isFalse();
    assertThat(credentials.revoke(id)).isTrue();
    assertThat(credentials.lookup(credential)).isEmpty();
    assertThat(credentials.exists(credential)).isTrue();
    assertThat(credentials.activeCredentialIds()).singleElement().satisfies(idBytes -> {
      assertThat(idBytes).containsExactly(synced);
    });
    assertThat(credentials.recordUse(credential, 10, true)).isFalse();
    assertThat(credentials.deleteRevoked(id)).isTrue();
  }

  @ParameterizedTest
  @ValueSource(booleans = { true, false })
  void signsInWithAnExistingCosePublicKey(boolean sendsUserHandle) throws Exception {
    var generator = KeyPairGenerator.getInstance("EC");
    generator.initialize(new ECGenParameterSpec("secp256r1"));
    var keyPair = generator.generateKeyPair();
    var point = ((ECPublicKey) keyPair.getPublic()).getW();
    var hex = HexFormat.of();
    // Stored EC2 COSE key: kty=2, alg=-7, crv=1, x and y as 32-byte coordinates.
    byte[] publicKey = hex.parseHex("a5010203262001215820%064x225820%064x"
            .formatted(point.getAffineX(), point.getAffineY()));
    byte[] credentialId = { 3, 7, 11 };
    byte[] handle = bloggers.getOrCreatePasskeyAccountId();
    credentials.insert("Existing key", new PasskeyRepository.Credential(credentialId, publicKey, 3, false, false));

    String session = "existing-passkey";
    var options = mvc.post().uri(BASE + "/login/options").header("Origin", ORIGIN)
            .header(HEADER_AUTHENTICATION_INFO, session).exchange();
    assertThat(options).hasStatusOk();
    String assertion = assertion(options.getResponse().getContentAsByteArray(), keyPair, credentialId,
            sendsUserHandle ? handle : null, 4);
    mvc.post().uri(BASE + "/login").header("Origin", ORIGIN).header(HEADER_AUTHENTICATION_INFO, session)
            .contentType(MediaType.APPLICATION_JSON).content(assertion)
            .assertThat().hasStatusOk().bodyJson().extractingPath("$.email").isEqualTo("passkey@example.test");
    assertThat(credentials.lookup(credentialId)).get().extracting(PasskeyRepository.Credential::signatureCount)
            .isEqualTo(4L);
    assertThat(loginMails()).singleElement().satisfies(mail -> {
      assertThat(mail.getStatus()).isEqualTo(MailStatus.PENDING);
      assertThat(mail.getContent()).contains("登录方式：Passkey", "登录时间（UTC）");
    });
  }

  @Test
  void requiresFreshConfirmationForEachSecretChange() throws Exception {
    var generator = KeyPairGenerator.getInstance("EC");
    generator.initialize(new ECGenParameterSpec("secp256r1"));
    var keyPair = generator.generateKeyPair();
    var point = ((ECPublicKey) keyPair.getPublic()).getW();
    byte[] publicKey = HexFormat.of().parseHex("a5010203262001215820%064x225820%064x"
            .formatted(point.getAffineX(), point.getAffineY()));
    byte[] credentialId = { 3, 7, 12 };
    byte[] handle = bloggers.getOrCreatePasskeyAccountId();
    credentials.insert("Settings key", new PasskeyRepository.Credential(credentialId, publicKey, 3, false, false));
    String session = bloggerSession("secret-confirmation");
    String endpoint = "/api/console/settings/secret";
    String clear = "{\"name\":\"mail.smtp.password\",\"action\":\"clear\"}";

    var options = secretOptions(endpoint, session, clear).exchange();
    assertThat(options).hasStatusOk().bodyJson().extractingPath("$.publicKey.userVerification").isEqualTo("required");
    String assertion = assertion(options.getResponse().getContentAsByteArray(), keyPair, credentialId, handle, 4);
    var mapper = JsonMapper.builder().build();
    String differentAction = mapper.writeValueAsString(Map.of("name", "mail.smtp.password", "action", "replace",
            "value", "test-secret", "assertion", assertion));
    secretUpdate(endpoint, session, differentAction).assertThat().hasStatus(401);

    options = secretOptions(endpoint, session, clear).exchange();
    assertThat(options).hasStatusOk();
    assertion = assertion(options.getResponse().getContentAsByteArray(), keyPair, credentialId, handle, 4);
    String confirmed = mapper.writeValueAsString(Map.of("name", "mail.smtp.password", "action", "clear", "assertion", assertion));
    secretUpdate(endpoint, session, confirmed).assertThat().hasStatus(204);
    secretUpdate(endpoint, session, confirmed).assertThat().hasStatus(401);

    String originalName = settingService.getSettingValue("site.name");
    var batch = Map.of("changes", Map.of("site.name", "Confirmed site name"),
            "secrets", Map.of("mail.smtp.password", Map.of("action", "clear")));
    try {
      String rejected = mapper.writeValueAsString(Map.of("batch", batch, "password", "wrong password"));
      secretUpdate(endpoint, session, rejected).assertThat().hasStatus(400);
      assertThat(settingService.getSettingValue("site.name")).isEqualTo(originalName);

      String accepted = mapper.writeValueAsString(Map.of("batch", batch, "password", "backup password"));
      secretUpdate(endpoint, session, accepted).assertThat().hasStatus(204);
      assertThat(settingService.getSettingValue("site.name")).isEqualTo("Confirmed site name");
    }
    finally {
      settingService.update("site.name", originalName);
    }
  }

  private MockMvcTester.MockMvcRequestBuilder secretOptions(String endpoint, String session, String body) {
    return mvc.post().uri(endpoint + "/options").header("Origin", ORIGIN).header("X-Today-Blog-Secret-Write", "1")
            .header(HEADER_AUTHENTICATION_INFO, session).contentType(MediaType.APPLICATION_JSON).content(body);
  }

  @Test
  void revealsSavedSecretOnlyAfterPasswordConfirmation() {
    String session = bloggerSession("secret-reveal-password");
    String saved = "smtp-reveal-fixture";
    entities.updateById(new SettingEntity(SECRET_SETTING, SecretSettingsCipher.load(secretKeyFile).encrypt(SECRET_SETTING, saved)));

    secretReveal("", session, "{\"id\":\"mail.smtp.password\"}", "192.0.2.1").assertThat().hasStatus(400);
    secretReveal("", session, """
            {"id":"mail.smtp.password","password":"backup password","assertion":"{}"}
            """, "192.0.2.1").assertThat().hasStatus(400);
    secretReveal("", session, """
            {"id":"mail.smtp.password","password":"wrong password"}
            """, "192.0.2.1").assertThat().hasStatus(400);

    secretReveal("", session, """
            {"id":"mail.smtp.password","password":"backup password"}
            """, "192.0.2.1").assertThat().hasStatusOk().hasHeader(HttpHeaders.CACHE_CONTROL, "no-store")
            .bodyJson().extractingPath("$.value").isEqualTo(saved);
    secretReveal("", session, "{\"id\":\"mail.smtp.password\"}", "192.0.2.1").assertThat().hasStatus(400);

    mvc.get().uri("/api/console/settings?name=mail.smtp.password").header(HEADER_AUTHENTICATION_INFO, session)
            .assertThat().hasStatusOk().bodyJson().doesNotHavePath("$[0].value");
    assertThat(entities.findById(SettingEntity.class, SECRET_SETTING).getValue()).startsWith("enc:v1:test:");
  }

  @Test
  void rejectsUntrustedAndUnauthorizedSecretRevealRequests() {
    String session = bloggerSession("secret-reveal-boundary");
    String body = "{\"id\":\"mail.smtp.password\",\"password\":\"backup password\"}";
    secretReveal("", "anonymous-secret-reveal", body, "192.0.2.2").assertThat().hasStatus(401);
    secretReveal("", session, body, "192.0.2.2")
            .with((request, context) -> request.removeHeader("X-Today-Blog-Secret-Read"))
            .assertThat().hasStatus(400);
    secretReveal("", session, body, "192.0.2.2").header("Sec-Fetch-Site", "cross-site").assertThat().hasStatus(400);
    secretReveal("", session, "{\"id\":\"site.name\",\"password\":\"backup password\"}", "192.0.2.2")
            .assertThat().hasStatus(400);

    var key = mvc.post().uri("/api/console/api-keys").header(HEADER_AUTHENTICATION_INFO, session)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"secret-reveal-boundary\",\"scopes\":[\"article:read\"]}").exchange();
    assertThat(key).hasStatus(201);
    String token = JsonMapper.builder().build().readTree(key.getResponse().getContentAsByteArray()).path("value").asString();
    secretReveal("", session, body, "192.0.2.2").header("X-API-Key", token).assertThat().hasStatus(403);
    secretReveal("/options", session, "{\"id\":\"mail.smtp.password\"}", "192.0.2.2")
            .header("X-API-Key", token).assertThat().hasStatus(403);
    secretReveal("/options", session, "{\"id\":\"mail.smtp.password\"}", "192.0.2.2")
            .header("Sec-Fetch-Site", "cross-site").assertThat().hasStatus(400);
  }

  @Test
  void bindsPasskeyConfirmationToOneSecretReveal() throws Exception {
    var generator = KeyPairGenerator.getInstance("EC");
    generator.initialize(new ECGenParameterSpec("secp256r1"));
    var keyPair = generator.generateKeyPair();
    var point = ((ECPublicKey) keyPair.getPublic()).getW();
    byte[] publicKey = HexFormat.of().parseHex("a5010203262001215820%064x225820%064x"
            .formatted(point.getAffineX(), point.getAffineY()));
    byte[] credentialId = { 3, 7, 13 };
    byte[] handle = bloggers.getOrCreatePasskeyAccountId();
    credentials.insert("Reveal key", new PasskeyRepository.Credential(credentialId, publicKey, 3, false, false));
    String session = bloggerSession("secret-reveal-passkey");
    String saved = "passkey-reveal-fixture";
    entities.updateById(new SettingEntity(SECRET_SETTING, SecretSettingsCipher.load(secretKeyFile).encrypt(SECRET_SETTING, saved)));
    String endpoint = "/api/console/settings/secret";
    String clear = "{\"name\":\"mail.smtp.password\",\"action\":\"clear\"}";
    String reveal = "{\"id\":\"mail.smtp.password\"}";
    var mapper = JsonMapper.builder().build();

    var options = secretOptions(endpoint, session, clear).exchange();
    assertThat(options).hasStatusOk();
    String assertion = assertion(options.getResponse().getContentAsByteArray(), keyPair, credentialId, handle, 4);
    secretReveal("", session, mapper.writeValueAsString(Map.of("id", SECRET_SETTING, "assertion", assertion)), "192.0.2.3")
            .assertThat().hasStatus(401);

    options = secretReveal("/options", session, reveal, "192.0.2.3").exchange();
    assertThat(options).hasStatusOk().hasHeader(HttpHeaders.CACHE_CONTROL, "no-store")
            .bodyJson().extractingPath("$.publicKey.userVerification").isEqualTo("required");
    assertion = assertion(options.getResponse().getContentAsByteArray(), keyPair, credentialId, handle, 4);
    secretUpdate(endpoint, session, mapper.writeValueAsString(Map.of("name", SECRET_SETTING, "action", "clear", "assertion", assertion)))
            .with((request, context) -> request.setRemoteAddr("192.0.2.3")).assertThat().hasStatus(401);

    options = secretReveal("/options", session, reveal, "192.0.2.3").exchange();
    assertThat(options).hasStatusOk();
    assertion = assertion(options.getResponse().getContentAsByteArray(), keyPair, credentialId, handle, 4);
    String confirmed = mapper.writeValueAsString(Map.of("id", SECRET_SETTING, "assertion", assertion));
    secretReveal("", session, confirmed, "192.0.2.3").assertThat().hasStatusOk()
            .hasHeader(HttpHeaders.CACHE_CONTROL, "no-store").bodyJson().extractingPath("$.value").isEqualTo(saved);
    secretReveal("", session, confirmed, "192.0.2.3").assertThat().hasStatus(401);
    assertThat(settingService.getSettingValue(SECRET_SETTING)).isEqualTo(saved);
  }

  private MockMvcTester.MockMvcRequestBuilder secretReveal(String suffix, String session, String body, String remoteAddress) {
    return mvc.post().uri(REVEAL_ENDPOINT + suffix).header("Origin", ORIGIN).header("X-Today-Blog-Secret-Read", "1")
            .header(HEADER_AUTHENTICATION_INFO, session).contentType(MediaType.APPLICATION_JSON).content(body)
            .with((request, context) -> request.setRemoteAddr(remoteAddress));
  }

  private MockMvcTester.MockMvcRequestBuilder secretUpdate(String endpoint, String session, String body) {
    return mvc.put().uri(endpoint).header("Origin", ORIGIN).header("X-Today-Blog-Secret-Write", "1")
            .header(HEADER_AUTHENTICATION_INFO, session).contentType(MediaType.APPLICATION_JSON).content(body);
  }

  private static String assertion(byte[] options, java.security.KeyPair keyPair, byte[] credentialId,
          byte[] userHandle, int counter) throws Exception {
    var mapper = JsonMapper.builder().build();
    String challenge = mapper.readTree(options).path("publicKey").path("challenge").asString();
    byte[] clientData = mapper.writeValueAsBytes(Map.of("type", "webauthn.get", "challenge", challenge, "origin", ORIGIN));
    var hash = MessageDigest.getInstance("SHA-256");
    byte[] authenticatorData = ByteBuffer.allocate(37).put(hash.digest("localhost".getBytes(StandardCharsets.UTF_8)))
            .put((byte) 0x05).putInt(counter).array();
    var signature = Signature.getInstance("SHA256withECDSA");
    signature.initSign(keyPair.getPrivate());
    signature.update(authenticatorData);
    signature.update(hash.digest(clientData));
    var base64 = Base64.getUrlEncoder().withoutPadding();
    var assertion = mapper.createObjectNode();
    assertion.put("id", base64.encodeToString(credentialId));
    assertion.put("type", "public-key");
    assertion.putObject("clientExtensionResults");
    var response = assertion.putObject("response");
    response.put("clientDataJSON", base64.encodeToString(clientData));
    response.put("authenticatorData", base64.encodeToString(authenticatorData));
    response.put("signature", base64.encodeToString(signature.sign()));
    response.put("userHandle", userHandle == null ? null : base64.encodeToString(userHandle));
    return assertion.toString();
  }

  @Test
  void anExpiredCeremonyCannotReachCredentialLookup() {
    AtomicLong time = new AtomicLong();
    var repository = mock(PasskeyRepository.class);
    var bloggers = mock(BloggerService.class);
    Blogger account = new Blogger(bloggerId);
    account.setPasskeyAccountId(new byte[32]);
    when(bloggers.getBlogger()).thenReturn(account);
    when(repository.activeCredentialIds()).thenReturn(List.of(new byte[] { 1 }));
    var settings = mock(PasskeySettings.class);
    var policy = new PasskeySettings.Policy(true, "localhost", Set.of(ORIGIN), "test");
    when(settings.current()).thenReturn(policy);
    var passkeys = new PasskeyService(settings, repository, bloggers, encoder, time::get);
    Session session = mock(Session.class);
    when(session.getId()).thenReturn("expires");
    assertThat(passkeys.startLogin(session, ORIGIN, policy)).isNotNull();
    clearInvocations(repository);
    time.set(Duration.ofMinutes(3).toNanos());

    assertThatThrownBy(() -> passkeys.finishLogin(session, ORIGIN, "{}")).isInstanceOf(ProblemException.class)
            .hasNoCause();
    verifyNoInteractions(repository);
  }

  private List<Mail> loginMails() {
    return entities.find(Mail.class, Map.of("subject", "博客后台登录提醒")).stream()
            .filter(mail -> "passkey@example.test".equals(mail.getTo())).toList();
  }

  private String bloggerSession(String id) {
    var session = sessions.retrieveSession(id);
    session.setAttribute(LoginSessions.BLOGGER_AUTHENTICATED, Boolean.TRUE);
    return session.getId();
  }
}
