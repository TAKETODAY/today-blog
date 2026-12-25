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

package cn.taketoday.blog.web.console;

import java.util.List;

import cn.taketoday.blog.config.LoginSessions;
import cn.taketoday.blog.problem.CommonProblems;
import cn.taketoday.blog.problem.ProblemException;
import cn.taketoday.blog.web.interceptor.RequiresBlogger;
import cn.taketoday.blog.web.security.Authentication;
import cn.taketoday.blog.web.security.AuthenticationResolver;
import cn.taketoday.blog.web.security.SessionAuthentication;
import infra.http.HttpHeaders;
import infra.http.HttpStatus;
import infra.session.Session;
import infra.web.ServerHttpExchange;
import infra.web.annotation.DELETE;
import infra.web.annotation.GET;
import infra.web.annotation.PathVariable;
import infra.web.annotation.RequestMapping;
import infra.web.annotation.ResponseStatus;
import infra.web.annotation.RestController;
import lombok.RequiredArgsConstructor;

/**
 * 博主浏览器登录会话管理。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/09
 */
@RequiresBlogger
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/console/sessions")
class LoginSessionConsoleHttpHandler {

  private final LoginSessions loginSessions;

  private final AuthenticationResolver identities;

  @GET
  public List<LoginSessions.SessionView> list(ServerHttpExchange exchange) {
    return loginSessions.list(getCurrentSession(exchange));
  }

  @DELETE("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void revoke(@PathVariable String id, ServerHttpExchange exchange) {
    loginSessions.revoke(getCurrentSession(exchange), id);
  }

  @DELETE
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void revokeOthers(ServerHttpExchange exchange) {
    loginSessions.revokeOthers(getCurrentSession(exchange));
  }

  private Session getCurrentSession(ServerHttpExchange exchange) {
    exchange.setHeader(HttpHeaders.CACHE_CONTROL, HttpHeaders.NO_STORE);
    Authentication authentication = identities.resolve(exchange);
    if (authentication instanceof SessionAuthentication browser) {
      return browser.session();
    }
    throw new ProblemException(CommonProblems.AUTH_REQUIRED);
  }
}
