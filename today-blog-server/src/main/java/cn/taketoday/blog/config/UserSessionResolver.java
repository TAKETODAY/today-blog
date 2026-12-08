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

package cn.taketoday.blog.config;

import org.jspecify.annotations.Nullable;

import java.util.Optional;

import cn.taketoday.blog.UnauthorizedException;
import cn.taketoday.blog.model.ApiKey;
import cn.taketoday.blog.model.Blogger;
import cn.taketoday.blog.service.ApiKeyService;
import cn.taketoday.blog.service.BloggerService;
import cn.taketoday.blog.web.LoginInfo;
import infra.session.Session;
import infra.session.SessionManagerOperations;
import infra.stereotype.Component;
import infra.web.HttpExchangeHolder;
import infra.web.ServerHttpExchange;

/**
 * 从浏览器会话或 API Key 解析博主身份。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2022/8/12 21:47
 */
@Component
public class UserSessionResolver {

  private final SessionManagerOperations sessionManagerOperations;

  private final ApiKeyService apiKeyService;

  private final BloggerService bloggers;

  public UserSessionResolver(SessionManagerOperations sessionManagerOperations,
          ApiKeyService apiKeyService, BloggerService bloggers) {
    this.sessionManagerOperations = sessionManagerOperations;
    this.apiKeyService = apiKeyService;
    this.bloggers = bloggers;
  }

  /**
   * 解析当前请求身份。显式 API Key 优先于会话，认证结果只缓存在当前请求。
   */
  public LoginInfo resolve(ServerHttpExchange exchange) {
    Object cached = exchange.getAttribute(LoginInfo.class.getName());
    if (cached instanceof LoginInfo info) {
      return info;
    }
    LoginInfo info = new LoginInfo();
    if (usesApiKey(exchange)) {
      String value = ApiKeyService.extractValue(exchange.getHeader("Authorization"), exchange.getHeader("X-API-Key"));
      ApiKey key = apiKeyService.findActive(value);
      if (key == null || key.getBloggerId() == null) {
        throw new UnauthorizedException("auth.invalid_api_key");
      }
      Blogger blogger = bloggers.activeAccount(key.getBloggerId());
      if (blogger == null) {
        throw new UnauthorizedException("auth.invalid_api_key");
      }
      apiKeyService.recordUse(key);
      info.setBlogger(blogger);
    }
    else {
      Session session = sessionManagerOperations.getSession(exchange, false);
      if (session != null) {
        if (session.getAttribute(Blogger.AccountIdAttribute) instanceof Integer id) {
          Blogger blogger = bloggers.activeAccount(id);
          if (blogger == null) {
            session.invalidate();
          }
          info.setBlogger(blogger);
        }
        else {
          Blogger legacy = Blogger.find(session);
          Blogger blogger = legacy == null || legacy.getId() == null ? legacy : bloggers.activeAccount(legacy.getId());
          if (blogger != null) {
            info.setBlogger(blogger);
          }
          else if (legacy != null || session.getAttribute("userInfo") != null) {
            // Discard sessions that still hold only the removed User identity.
            session.invalidate();
          }
        }
      }
    }
    exchange.setAttribute(LoginInfo.class.getName(), info);
    return info;
  }

  public boolean usesApiKey(ServerHttpExchange request) {
    String authorization = request.getHeader("Authorization");
    return request.getHeader("X-API-Key") != null
            || (authorization != null && (authorization.equalsIgnoreCase("Bearer")
            || authorization.regionMatches(true, 0, "Bearer ", 0, 7)));
  }

  /**
   * 获取当前登录的博主
   */
  @Nullable
  public Blogger getLoggedInBlogger() {
    return getLoggedInBlogger(HttpExchangeHolder.required());
  }

  /**
   * 获取当前登录的博主
   */
  @Nullable
  public Blogger getLoggedInBlogger(ServerHttpExchange request) {
    return resolve(request).getBlogger();
  }

  /**
   * 获取当前登录的博主
   */
  public Optional<Blogger> loggedInBlogger() {
    return Optional.ofNullable(getLoggedInBlogger());
  }

  /**
   * 获取当前登录的博主
   */
  public Optional<Blogger> loggedInBlogger(ServerHttpExchange request) {
    return Optional.ofNullable(getLoggedInBlogger(request));
  }

}
