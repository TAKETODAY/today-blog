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

import cn.taketoday.blog.config.BloggerIdentityResolver;
import cn.taketoday.blog.config.LoginSessions;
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
 * <p>状态接口供登录页查询；登录和注册均分为获取 WebAuthn 选项和提交凭据响应两步。
 * 管理操作需要已登录的博主会话。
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

  private final BloggerIdentityResolver identities;

  /**
   * 查询 Passkey 功能是否启用，以及当前是否有可用于登录的凭据。
   *
   * @param exchange 当前 HTTP 请求上下文
   * @return 包含 {@code enabled} 和 {@code loginAvailable} 的状态；未启用时不可登录
   */
  @GET("/status")
  public Map<String, Boolean> status(ServerHttpExchange exchange) {
    noStore(exchange);
    boolean enabled = settings.current().enabled();
    return Map.of("enabled", enabled, "loginAvailable", enabled && passkeys.hasActivePasskeys());
  }

  /**
   * 读取当前站点的 Passkey 设置，功能关闭时也可查询。
   *
   * @param exchange 已登录博主的 HTTP 请求上下文
   * @return 当前 Passkey 设置
   */
  @GET("/settings")
  public SettingsView settings(ServerHttpExchange exchange) {
    managementSession(exchange);
    return SettingsView.from(settings.current());
  }

  /**
   * 验证博主的当前密码后，保存 Passkey 开关、依赖方 ID 和受信任来源。
   *
   * @param exchange 已登录博主的 HTTP 请求上下文
   * @param form 待保存的设置及用于确认身份的当前密码
   * @return 保存后的 Passkey 设置
   */
  @PUT(path = "/settings", consumes = MediaType.APPLICATION_JSON_VALUE)
  @RequestLimit(count = 5, unit = TimeUnit.MINUTES, authentication = true)
  public SettingsView updateSettings(ServerHttpExchange exchange, @Valid @RequestBody SettingsForm form) {
    passkeys.confirmPassword(managementSession(exchange), form.password());
    return SettingsView.from(settings.save(form.enabled(), form.rpId(), form.origins()));
  }

  /**
   * 为受信任来源生成 WebAuthn 登录选项，并将挑战绑定到当前浏览器会话。
   *
   * @param exchange 当前 HTTP 请求上下文，携带 {@code Origin} 请求头
   * @return WebAuthn 登录选项的 JSON；没有可用凭据时返回 204
   */
  @POST("/login/options")
  @RequestLimit(count = 15, unit = TimeUnit.MINUTES, authentication = true)
  public ResponseEntity<String> loginOptions(ServerHttpExchange exchange) {
    var policy = settings.current();
    String origin = trustedOrigin(exchange, policy);
    String options = passkeys.startLogin(sessions.getSession(exchange), origin, policy);
    return options == null ? ResponseEntity.noContent().build() : json(options);
  }

  /**
   * 验证浏览器返回的 WebAuthn 断言。验证成功后更新浏览器会话并发布登录成功事件。
   *
   * @param exchange 发起登录挑战时使用的浏览器会话对应的 HTTP 请求上下文
   * @param response 浏览器返回的 WebAuthn 登录断言 JSON
   * @return 登录成功后的博主会话视图
   */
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

  /**
   * 列出当前站点的 Passkey 摘要，包括已撤销的凭据。
   *
   * @param exchange 已登录博主的 HTTP 请求上下文
   * @return Passkey 凭据摘要列表
   */
  @GET
  @RequestLimit(count = 30, unit = TimeUnit.MINUTES, authentication = true)
  public List<PasskeyRepository.Summary> list(ServerHttpExchange exchange) {
    requireEnabled(exchange, settings.current());
    return passkeys.list(managementSession(exchange));
  }

  /**
   * 验证博主的当前密码后，生成 WebAuthn 注册选项，并将挑战与当前浏览器会话关联。
   *
   * @param exchange 已登录博主的 HTTP 请求上下文，携带受信任的 {@code Origin}
   * @param form 用于确认身份的当前密码
   * @return WebAuthn 注册选项的 JSON
   */
  @POST(path = "/registration/options", consumes = MediaType.APPLICATION_JSON_VALUE)
  @RequestLimit(count = 5, unit = TimeUnit.MINUTES, authentication = true)
  public ResponseEntity<String> registrationOptions(ServerHttpExchange exchange, @Valid @RequestBody PasswordForm form) {
    var policy = settings.current();
    String origin = trustedOrigin(exchange, policy);
    return json(passkeys.startRegistration(managementSession(exchange), origin, form.password(), policy));
  }

  /**
   * 验证注册响应并保存新 Passkey，成功时返回 204。
   *
   * @param exchange 发起注册挑战时使用的博主会话对应的 HTTP 请求上下文
   * @param form 凭据显示名称和浏览器返回的 WebAuthn 注册响应
   */
  @POST(path = "/registration", consumes = MediaType.APPLICATION_JSON_VALUE)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @RequestLimit(count = 10, unit = TimeUnit.MINUTES, authentication = true)
  public void register(ServerHttpExchange exchange, @Valid @RequestBody RegistrationForm form) {
    String origin = trustedOrigin(exchange, settings.current());
    passkeys.finishRegistration(managementSession(exchange), origin, form.name(), form.credential());
  }

  /**
   * 验证博主的当前密码后撤销有效 Passkey，使其无法再用于登录。撤销后保留凭据记录。
   *
   * @param exchange 已登录博主的 HTTP 请求上下文，携带受信任的 {@code Origin}
   * @param id 待撤销的 Passkey 记录 ID
   * @param form 用于确认身份的当前密码
   */
  @POST(path = "/{id}/revoke", consumes = MediaType.APPLICATION_JSON_VALUE)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @RequestLimit(count = 5, unit = TimeUnit.MINUTES, authentication = true)
  public void revoke(ServerHttpExchange exchange, @PathVariable long id, @Valid @RequestBody PasswordForm form) {
    trustedOrigin(exchange, settings.current());
    passkeys.remove(managementSession(exchange), id, form.password(), false);
  }

  /**
   * 验证博主的当前密码后，永久删除已撤销的 Passkey 记录。
   *
   * @param exchange 已登录博主的 HTTP 请求上下文，携带受信任的 {@code Origin}
   * @param id 待删除的 Passkey 记录 ID
   * @param form 用于确认身份的当前密码
   */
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

  /**
   * 需要再次确认身份的管理请求。
   *
   * @param password 博主当前密码
   */
  @NullUnmarked
  record PasswordForm(@NotBlank @Size(max = 256) String password) {
  }

  /**
   * Passkey 设置更新请求。
   *
   * @param enabled 是否启用 Passkey
   * @param rpId WebAuthn 依赖方 ID
   * @param origins 以逗号或换行分隔的受信任来源列表
   * @param password 博主当前密码
   */
  @NullUnmarked
  record SettingsForm(@NotNull Boolean enabled, @NotNull @Size(max = 253) String rpId,
          @NotNull @Size(max = 8192) String origins, @NotBlank @Size(max = 256) String password) {
  }

  /**
   * 供后台账户设置页读取的 Passkey 配置。
   *
   * @param enabled 是否启用 Passkey
   * @param rpId WebAuthn 依赖方 ID
   * @param origins 排序后的受信任来源列表，每行一个来源
   */
  record SettingsView(boolean enabled, String rpId, String origins) {

    static SettingsView from(PasskeySettings.Policy policy) {
      return new SettingsView(policy.enabled(), policy.rpId(), policy.originList());
    }
  }

  /**
   * 完成 Passkey 注册的请求。
   *
   * @param name 用于管理界面展示的 Passkey 名称
   * @param credential 浏览器返回的 WebAuthn 注册响应 JSON
   */
  @NullUnmarked
  record RegistrationForm(@NotBlank @Size(max = 80) String name, @NotBlank @Size(max = 65_536) String credential) {
  }
}
