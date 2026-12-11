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

import org.jspecify.annotations.NullUnmarked;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import cn.taketoday.blog.config.LoginSessions;
import cn.taketoday.blog.config.UserSessionResolver;
import cn.taketoday.blog.model.Blogger;
import cn.taketoday.blog.problem.CommonProblems;
import cn.taketoday.blog.problem.ProblemException;
import cn.taketoday.blog.web.http.BloggerSessionView;
import cn.taketoday.blog.web.interceptor.RequestLimit;
import infra.http.HttpHeaders;
import infra.http.HttpStatus;
import infra.http.MediaType;
import infra.http.ResponseEntity;
import infra.session.Session;
import infra.session.SessionManagerOperations;
import infra.web.ServerHttpExchange;
import infra.web.annotation.GET;
import infra.web.annotation.POST;
import infra.web.annotation.PUT;
import infra.web.annotation.PathVariable;
import infra.web.annotation.RequestBody;
import infra.web.annotation.RequestMapping;
import infra.web.annotation.ResponseStatus;
import infra.web.annotation.RestController;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;

/**
 * 浏览器会话专用的 Passkey 登录与管理接口。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/08
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/auth/passkeys")
class PasskeyHttpHandler {

  private final PasskeySettings settings;

  private final PasskeyService passkeys;

  private final SessionManagerOperations sessions;

  private final LoginSessions loginSessions;

  private final UserSessionResolver identities;

  @GET("/status")
  public Map<String, Boolean> status(ServerHttpExchange exchange) {
    noStore(exchange);
    boolean enabled = settings.current().enabled();
    return Map.of("enabled", enabled, "loginAvailable", enabled && passkeys.hasActivePasskeys());
  }

  @GET("/settings")
  public SettingsView settings(ServerHttpExchange exchange) {
    managementSession(exchange);
    return SettingsView.from(settings.current());
  }

  @PUT(path = "/settings", consumes = MediaType.APPLICATION_JSON_VALUE)
  @RequestLimit(count = 5, unit = TimeUnit.MINUTES, authentication = true)
  public SettingsView updateSettings(ServerHttpExchange exchange, @Valid @RequestBody SettingsForm form) {
    passkeys.confirmPassword(managementSession(exchange), form.password());
    return SettingsView.from(settings.save(form.enabled(), form.rpId(), form.origins()));
  }

  @POST("/login/options")
  @RequestLimit(count = 15, unit = TimeUnit.MINUTES, authentication = true)
  public ResponseEntity<String> loginOptions(ServerHttpExchange exchange) {
    var policy = settings.current();
    String origin = trustedOrigin(exchange, policy);
    String options = passkeys.startLogin(sessions.getSession(exchange), origin, policy);
    return options == null ? ResponseEntity.noContent().build() : json(options);
  }

  @POST(path = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
  @RequestLimit(count = 15, unit = TimeUnit.MINUTES, authentication = true)
  public BloggerSessionView login(ServerHttpExchange exchange, @RequestBody String response) {
    String origin = trustedOrigin(exchange, settings.current());
    Session session = sessions.getSession(exchange, false);
    if (session == null) {
      throw new ProblemException(CommonProblems.INVALID_CREDENTIALS);
    }
    Blogger blogger = passkeys.finishLogin(session, origin, response);
    loginSessions.signInBlogger(exchange, "passkey", blogger.getEmail());
    return BloggerSessionView.from(blogger);
  }

  @GET
  @RequestLimit(count = 30, unit = TimeUnit.MINUTES, authentication = true)
  public List<PasskeyRepository.Summary> list(ServerHttpExchange exchange) {
    requireEnabled(exchange, settings.current());
    return passkeys.list(managementSession(exchange));
  }

  @POST(path = "/registration/options", consumes = MediaType.APPLICATION_JSON_VALUE)
  @RequestLimit(count = 5, unit = TimeUnit.MINUTES, authentication = true)
  public ResponseEntity<String> registrationOptions(ServerHttpExchange exchange, @Valid @RequestBody PasswordForm form) {
    var policy = settings.current();
    String origin = trustedOrigin(exchange, policy);
    return json(passkeys.startRegistration(managementSession(exchange), origin, form.password(), policy));
  }

  @POST(path = "/registration", consumes = MediaType.APPLICATION_JSON_VALUE)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @RequestLimit(count = 10, unit = TimeUnit.MINUTES, authentication = true)
  public void register(ServerHttpExchange exchange, @Valid @RequestBody RegistrationForm form) {
    String origin = trustedOrigin(exchange, settings.current());
    passkeys.finishRegistration(managementSession(exchange), origin, form.name(), form.credential());
  }

  @POST(path = "/{id}/revoke", consumes = MediaType.APPLICATION_JSON_VALUE)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @RequestLimit(count = 5, unit = TimeUnit.MINUTES, authentication = true)
  public void revoke(ServerHttpExchange exchange, @PathVariable long id, @Valid @RequestBody PasswordForm form) {
    trustedOrigin(exchange, settings.current());
    passkeys.remove(managementSession(exchange), id, form.password(), false);
  }

  @POST(path = "/{id}/delete", consumes = MediaType.APPLICATION_JSON_VALUE)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @RequestLimit(count = 5, unit = TimeUnit.MINUTES, authentication = true)
  public void delete(ServerHttpExchange exchange, @PathVariable long id, @Valid @RequestBody PasswordForm form) {
    trustedOrigin(exchange, settings.current());
    passkeys.remove(managementSession(exchange), id, form.password(), true);
  }

  private Session managementSession(ServerHttpExchange exchange) {
    browserOnly(exchange);
    Session session = sessions.getSession(exchange, false);
    if (session == null || identities.getLoggedInBlogger(exchange) == null) {
      throw new ProblemException(CommonProblems.AUTH_REQUIRED);
    }
    return session;
  }

  private String trustedOrigin(ServerHttpExchange exchange, PasskeySettings.Policy policy) {
    requireEnabled(exchange, policy);
    String origin = exchange.getHeader(HttpHeaders.ORIGIN);
    if (origin == null || !policy.permits(origin)) {
      throw new ProblemException(CommonProblems.INVALID_REQUEST);
    }
    return origin;
  }

  private void browserOnly(ServerHttpExchange exchange) {
    noStore(exchange);
    if (identities.usesApiKey(exchange)) {
      throw new ProblemException(CommonProblems.NOT_FOUND);
    }
  }

  private void requireEnabled(ServerHttpExchange exchange, PasskeySettings.Policy policy) {
    browserOnly(exchange);
    if (!policy.enabled()) {
      throw new ProblemException(CommonProblems.NOT_FOUND);
    }
  }

  private static void noStore(ServerHttpExchange exchange) {
    exchange.setHeader(HttpHeaders.CACHE_CONTROL, HttpHeaders.NO_STORE);
  }

  private static ResponseEntity<String> json(String content) {
    return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(content);
  }

  @NullUnmarked
  record PasswordForm(@NotBlank @Size(max = 256) String password) {
  }

  @NullUnmarked
  record SettingsForm(@NotNull Boolean enabled, @NotNull @Size(max = 253) String rpId,
          @NotNull @Size(max = 8192) String origins, @NotBlank @Size(max = 256) String password) {
  }

  record SettingsView(boolean enabled, String rpId, String origins) {

    static SettingsView from(PasskeySettings.Policy policy) {
      return new SettingsView(policy.enabled(), policy.rpId(), policy.originList());
    }
  }

  @NullUnmarked
  record RegistrationForm(@NotBlank @Size(max = 80) String name, @NotBlank @Size(max = 65_536) String credential) {
  }
}
