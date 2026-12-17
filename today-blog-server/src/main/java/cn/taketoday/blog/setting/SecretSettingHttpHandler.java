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

import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.concurrent.TimeUnit;

import cn.taketoday.blog.passkey.PasskeyService;
import cn.taketoday.blog.problem.CommonProblems;
import cn.taketoday.blog.problem.ProblemException;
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
 * 将当前博主的身份确认限定在一次敏感设置写入。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/17
 */
@CustomLog
@RequiresBlogger
@RestController
@RequestMapping("/api/console/settings/secret")
class SecretSettingHttpHandler {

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
    Session session = browser(request);
    validate(form.name(), form.action(), form.value());
    String options = passkeys.startConfirmation(session, origin(request), purpose(form.name(), form.action(), form.value()));
    return options == null ? ResponseEntity.noContent().build() : ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(options);
  }

  @PUT(consumes = MediaType.APPLICATION_JSON_VALUE)
  @RequestLimit(count = 5, unit = TimeUnit.MINUTES, authentication = true)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void update(@RequestBody ConfirmedChange form, ServerHttpExchange request) {
    Session session = browser(request);
    validate(form.name(), form.action(), form.value());
    if ((form.password() == null) == (form.assertion() == null)) {
      throw invalid();
    }
    if (form.password() != null) {
      if (form.password().isBlank() || form.password().length() > 256) {
        throw invalid();
      }
      passkeys.confirmPassword(session, form.password());
    }
    else {
      passkeys.confirmPasskey(session, origin(request), purpose(form.name(), form.action(), form.value()), form.assertion());
    }
    settings.changeSecret(form.name(), form.value());
    log.info("博主更新敏感设置 [{}]，操作: {}", form.name(), form.action());
  }

  private Session browser(ServerHttpExchange request) {
    request.setHeader(HttpHeaders.CACHE_CONTROL, HttpHeaders.NO_STORE);
    // 自定义请求头和 JSON 请求体要求跨源预检；该接口不开放 CORS。
    String fetchSite = request.getHeader("Sec-Fetch-Site");
    if (!"1".equals(request.getHeader("X-Today-Blog-Secret-Write"))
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

  private void validate(@Nullable String name, @Nullable String action, @Nullable String value) {
    if (name == null || name.length() > 255 || (!"replace".equals(action) && !"clear".equals(action))) {
      throw invalid();
    }
    settings.requireSecret(name);
    if (("clear".equals(action) && value != null) || ("replace".equals(action)
            && (value == null || value.isEmpty() || value.length() > SecretSettingsCipher.MAX_VALUE_BYTES
            || value.getBytes(StandardCharsets.UTF_8).length > SecretSettingsCipher.MAX_VALUE_BYTES))) {
      throw invalid();
    }
  }

  private static String purpose(String name, String action, @Nullable String value) {
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256").digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
      return "setting:" + action + ':' + name + ':' + Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
    }
    catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 不可用", ex);
    }
  }

  private static ProblemException invalid() {
    return new ProblemException(CommonProblems.INVALID_REQUEST);
  }

  record Change(@Nullable String name, @Nullable String action, @Nullable String value) {

    @Override
    public String toString() {
      return "SecretSettingChange";
    }
  }

  record ConfirmedChange(@Nullable String name, @Nullable String action, @Nullable String value,
          @Nullable String password, @Nullable String assertion) {

    @Override
    public String toString() {
      return "ConfirmedSecretSettingChange";
    }
  }
}
