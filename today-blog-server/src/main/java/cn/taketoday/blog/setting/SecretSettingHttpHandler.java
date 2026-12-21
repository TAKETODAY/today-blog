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

package cn.taketoday.blog.setting;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;

import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import cn.taketoday.blog.passkey.PasskeyService;
import cn.taketoday.blog.problem.CommonProblems;
import cn.taketoday.blog.problem.ProblemException;
import cn.taketoday.blog.util.ObjectUtils;
import cn.taketoday.blog.web.interceptor.RequestLimit;
import cn.taketoday.blog.web.interceptor.RequiresBlogger;
import cn.taketoday.blog.web.security.AuthenticationResolver;
import cn.taketoday.blog.web.security.SessionAuthentication;
import infra.http.HttpHeaders;
import infra.http.HttpStatus;
import infra.http.MediaType;
import infra.http.ResponseEntity;
import infra.session.Session;
import infra.web.ServerHttpExchange;
import infra.web.annotation.POST;
import infra.web.annotation.PUT;
import infra.web.annotation.RequestBody;
import infra.web.annotation.RequestMapping;
import infra.web.annotation.ResponseStatus;
import infra.web.annotation.RestController;
import lombok.CustomLog;

/**
 * 将当前博主的身份确认限定在一次设置提交或一次敏感设置查看。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/17
 */
@CustomLog
@RequiresBlogger
@RestController
@RequestMapping("/api/console/settings/secret")
class SecretSettingHttpHandler {

  private static final String WRITE_HEADER = "X-Today-Blog-Secret-Write";

  private static final String READ_HEADER = "X-Today-Blog-Secret-Read";

  private final SettingService settings;

  private final PasskeyService passkeys;

  private final AuthenticationResolver identities;

  SecretSettingHttpHandler(SettingService settings, PasskeyService passkeys, AuthenticationResolver identities) {
    this.settings = settings;
    this.passkeys = passkeys;
    this.identities = identities;
  }

  @POST(path = "/options", consumes = MediaType.APPLICATION_JSON_VALUE)
  @RequestLimit(count = 10, unit = TimeUnit.MINUTES, authentication = true)
  public ResponseEntity<String> options(@RequestBody Change form, ServerHttpExchange request) {
    Session session = browser(request, WRITE_HEADER);
    var changes = validate(form.name(), form.action(), form.value(), form.batch());
    return confirmationOptions(session, request, updatePurpose(changes));
  }

  @PUT(consumes = MediaType.APPLICATION_JSON_VALUE)
  @RequestLimit(count = 5, unit = TimeUnit.MINUTES, authentication = true)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void update(@RequestBody ConfirmedChange form, ServerHttpExchange request) {
    Session session = browser(request, WRITE_HEADER);
    var changes = validate(form.name(), form.action(), form.value(), form.batch());
    confirm(session, request, form.password(), form.assertion(), () -> updatePurpose(changes));
    settings.updateWithSecrets(changes.values(), changes.secrets());
    log.info("博主更新设置，敏感设置键: {}，普通设置键: {}", changes.secrets().keySet(), changes.values().keySet());
  }

  @POST(path = "/reveal/options", consumes = MediaType.APPLICATION_JSON_VALUE)
  @RequestLimit(count = 10, unit = TimeUnit.MINUTES, authentication = true)
  public ResponseEntity<String> revealOptions(@RequestBody Reveal form, ServerHttpExchange request) {
    Session session = browser(request, READ_HEADER);
    String id = requireSecretId(form.id());
    return confirmationOptions(session, request, revealPurpose(id));
  }

  @POST(path = "/reveal", consumes = MediaType.APPLICATION_JSON_VALUE)
  @RequestLimit(count = 5, unit = TimeUnit.MINUTES, authentication = true)
  public RevealedSecret reveal(@RequestBody ConfirmedReveal form, ServerHttpExchange request) {
    Session session = browser(request, READ_HEADER);
    String id = requireSecretId(form.id());
    confirm(session, request, form.password(), form.assertion(), () -> revealPurpose(id));
    @Nullable String value;
    try {
      value = settings.getSettingValue(id);
    }
    catch (IllegalStateException ex) {
      throw ProblemException.of(CommonProblems.INTERNAL_ERROR, "setting.secret.unavailable");
    }
    log.info("博主查看敏感设置: {}", id);
    return new RevealedSecret(value);
  }

  private String requireSecretId(@Nullable String id) {
    if (id == null || id.length() > 255) {
      throw invalid();
    }
    ConsoleSettingAccess.requireGeneralSetting(id);
    settings.requireSecret(id);
    return id;
  }

  private static String revealPurpose(String id) {
    return "setting-reveal:" + id;
  }

  private ResponseEntity<String> confirmationOptions(Session session, ServerHttpExchange request, String purpose) {
    var options = passkeys.startConfirmation(session, origin(request), purpose);
    if (options == null) {
      return ResponseEntity.noContent().build();
    }
    return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(options);
  }

  private void confirm(Session session, ServerHttpExchange request, @Nullable String password,
          @Nullable String assertion, Supplier<String> passkeyPurpose) {
    if ((password == null) == (assertion == null)) {
      throw invalid();
    }
    if (password != null) {
      if (password.isBlank() || password.length() > 256) {
        throw invalid();
      }
      passkeys.confirmPassword(session, password);
    }
    else {
      passkeys.assertPasskeyValid(session, origin(request), passkeyPurpose.get(), assertion);
    }
  }

  private Session browser(ServerHttpExchange request, String header) {
    request.setHeader(HttpHeaders.CACHE_CONTROL, HttpHeaders.NO_STORE);
    // 自定义请求头和 JSON 请求体要求跨源预检；该接口不开放 CORS。
    String fetchSite = request.getHeader("Sec-Fetch-Site");
    if (!"1".equals(request.getHeader(header))
            || (fetchSite != null && !"same-origin".equals(fetchSite))) {
      throw invalid();
    }
    if (identities.resolve(request) instanceof SessionAuthentication browser) {
      return browser.session();
    }
    throw new ProblemException(CommonProblems.AUTH_REQUIRED);
  }

  private static String origin(ServerHttpExchange request) {
    String origin = request.getHeader(HttpHeaders.ORIGIN);
    if (origin == null) {
      throw invalid();
    }
    return origin;
  }

  private ValidatedChanges validate(@Nullable String name, @Nullable String action, @Nullable String value,
          @Nullable Batch batch) {
    if (batch == null) {
      if (name == null) {
        throw invalid();
      }
      batch = new Batch(Map.of(), Map.of(name, new SecretChange(action, value)));
    }
    else if (name != null || action != null || value != null) {
      throw invalid();
    }
    if (batch.changes() == null || batch.secrets() == null || batch.secrets().isEmpty()) {
      throw invalid();
    }

    var secrets = new TreeMap<String, @Nullable String>();
    for (var entry : batch.secrets().entrySet()) {
      var change = entry.getValue();
      if (change == null) {
        throw invalid();
      }
      secrets.put(requireSecretId(entry.getKey()), secretValue(change));
    }
    for (var entry : batch.changes().entrySet()) {
      String key = entry.getKey();
      ConsoleSettingAccess.requireGeneralSetting(key);
      if (entry.getValue() == null || secrets.containsKey(key)) {
        throw invalid();
      }
    }
    return new ValidatedChanges(batch.changes(), secrets);
  }

  private static @Nullable String secretValue(SecretChange change) {
    String value = change.value();
    if ("clear".equals(change.action()) && value == null) {
      return null;
    }
    if ("replace".equals(change.action()) && value != null && !value.isEmpty()
            && value.length() <= SecretSettingsCipher.MAX_VALUE_BYTES
            && value.getBytes(StandardCharsets.UTF_8).length <= SecretSettingsCipher.MAX_VALUE_BYTES) {
      return value;
    }
    throw invalid();
  }

  private static String updatePurpose(ValidatedChanges changes) {
    // 对设置键排序后，将同一次身份确认绑定到整批变更。
    var secrets = new TreeMap<String, String>();
    changes.secrets().forEach((key, value) -> secrets.put(key, value == null ? "" : value));
    var payload = ObjectUtils.getSharedMapper().writeValueAsBytes(List.of(new TreeMap<>(changes.values()), secrets));
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256").digest(payload);
      return "setting-batch:" + Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
    }
    catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 不可用", ex);
    }
  }

  private static ProblemException invalid() {
    return new ProblemException(CommonProblems.INVALID_REQUEST);
  }

  record Change(@Nullable String name, @Nullable String action, @Nullable String value,
          @Nullable Batch batch) {

    @Override
    public String toString() {
      return "SecretSettingChange";
    }
  }

  record ConfirmedChange(@Nullable String name, @Nullable String action, @Nullable String value,
          @Nullable Batch batch, @Nullable String password, @Nullable String assertion) {

    @Override
    public String toString() {
      return "ConfirmedSecretSettingChange";
    }
  }

  record Reveal(@Nullable String id) {
  }

  record ConfirmedReveal(@Nullable String id, @Nullable String password, @Nullable String assertion) {

    @Override
    public String toString() {
      return "ConfirmedSecretSettingReveal";
    }
  }

  record RevealedSecret(@JsonInclude(Include.ALWAYS) @Nullable String value) {

    @Override
    public String toString() {
      return "RevealedSecretSetting";
    }
  }

  record Batch(@Nullable Map<String, @Nullable String> changes, @Nullable Map<String, @Nullable SecretChange> secrets) {

    @Override
    public String toString() {
      return "SecretSettingBatch";
    }
  }

  record SecretChange(@Nullable String action, @Nullable String value) {

    @Override
    public String toString() {
      return "SecretChange";
    }
  }

  private record ValidatedChanges(Map<String, @Nullable String> values, Map<String, @Nullable String> secrets) {

    @Override
    public String toString() {
      return "ValidatedSettingChanges";
    }
  }
}
