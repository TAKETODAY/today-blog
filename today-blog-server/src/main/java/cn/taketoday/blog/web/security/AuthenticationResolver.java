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

package cn.taketoday.blog.web.security;

import org.jspecify.annotations.Nullable;

import java.util.Optional;

import cn.taketoday.blog.UnauthorizedException;
import cn.taketoday.blog.config.LoginSessions;
import cn.taketoday.blog.model.ApiKey;
import cn.taketoday.blog.model.Blogger;
import cn.taketoday.blog.service.ApiKeyService;
import cn.taketoday.blog.service.BloggerService;
import infra.http.HttpHeaders;
import infra.session.Session;
import infra.stereotype.Component;
import infra.web.ServerHttpExchange;

/**
 * 从浏览器会话或 API Key 解析博主身份。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2022/8/12 21:47
 */
@Component
public class AuthenticationResolver {

  private static final String API_KEY = "X-API-Key";

  private static final String AUTHENTICATION_ATTRIBUTE = AuthenticationResolver.class.getName() + ".authentication";

  private static final ResolvedAuthentication ANONYMOUS = new ResolvedAuthentication(new AnonymousAuthentication(), null);

  private final ApiKeyService apiKeyService;

  private final BloggerService bloggerService;

  public AuthenticationResolver(ApiKeyService apiKeyService, BloggerService bloggerService) {
    this.apiKeyService = apiKeyService;
    this.bloggerService = bloggerService;
  }

  /**
   * 解析当前请求身份。显式 API Key 优先于会话，认证结果只缓存在当前请求。
   */
  public Authentication resolve(ServerHttpExchange exchange) {
    return resolveAuthentication(exchange).authentication();
  }

  private ResolvedAuthentication resolveAuthentication(ServerHttpExchange exchange) {
    if (exchange.getAttribute(AUTHENTICATION_ATTRIBUTE) instanceof ResolvedAuthentication cached) {
      return cached;
    }
    String value = tryGetAPIKey(exchange);
    ResolvedAuthentication resolved = value != null ? authenticateApiKey(value) : authenticateSession(exchange);
    exchange.setAttribute(AUTHENTICATION_ATTRIBUTE, resolved);
    return resolved;
  }

  private ResolvedAuthentication authenticateApiKey(String value) {
    ApiKey key = apiKeyService.findActive(value);
    if (key == null) {
      throw new UnauthorizedException("auth.invalid_api_key");
    }
    Blogger blogger = bloggerService.findCurrentAccount();
    if (blogger == null || blogger.getId() == null) {
      throw new UnauthorizedException("auth.invalid_api_key");
    }
    apiKeyService.recordUse(key);
    var principal = new BloggerPrincipal(blogger.getEmail());
    return new ResolvedAuthentication(new APIKeyAuthentication(principal, key.scopes()), blogger);
  }

  private ResolvedAuthentication authenticateSession(ServerHttpExchange exchange) {
    Session session = exchange.getSession(false);
    if (!LoginSessions.isBloggerAuthenticated(session)) {
      return ANONYMOUS;
    }
    Blogger blogger = bloggerService.findCurrentAccount();
    if (blogger == null || blogger.getId() == null) {
      session.invalidate();
      return ANONYMOUS;
    }
    var principal = new BloggerPrincipal(blogger.getEmail());
    return new ResolvedAuthentication(new SessionAuthentication(principal, session), blogger);
  }

  /**
   * 判断请求是否显式提供 API Key，不验证凭据。
   */
  public boolean usesApiKey(ServerHttpExchange request) {
    return tryGetAPIKey(request) != null;
  }

  private static @Nullable String tryGetAPIKey(ServerHttpExchange request) {
    String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
    String apiKey = request.getHeader(API_KEY);
    String value = ApiKeyService.extractValue(authorization, apiKey);
    if (value != null) {
      return value;
    }
    if (apiKey != null || "Bearer".equalsIgnoreCase(authorization)) {
      // 空凭据也必须验证失败，不能回退到浏览器会话。
      return "";
    }
    return null;
  }

  public boolean hasBrowserSession(ServerHttpExchange exchange) {
    return resolve(exchange) instanceof SessionAuthentication;
  }

  public boolean isAuthenticated(ServerHttpExchange exchange) {
    return resolve(exchange).isAuthenticated();
  }

  public boolean isAPIKeyAuthenticated(ServerHttpExchange exchange) {
    return resolve(exchange) instanceof APIKeyAuthentication;
  }

  /**
   * 获取当前登录的博主
   */
  public @Nullable Blogger getLoggedInBlogger(ServerHttpExchange request) {
    return resolveAuthentication(request).blogger();
  }

  /**
   * 获取当前登录的博主
   */
  public Optional<Blogger> loggedInBlogger(ServerHttpExchange request) {
    return Optional.ofNullable(getLoggedInBlogger(request));
  }

  private record ResolvedAuthentication(Authentication authentication, @Nullable Blogger blogger) {
  }

}
