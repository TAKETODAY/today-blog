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

import cn.taketoday.blog.model.Blogger;
import cn.taketoday.blog.model.User;
import infra.session.Session;
import infra.session.SessionManagerOperations;
import infra.stereotype.Component;
import infra.web.ServerHttpExchange;

/**
 * 建立密码登录和 Passkey 登录共用的浏览器会话。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/08
 */
@Component
public class LoginSessions {

  private final SessionManagerOperations sessions;

  public LoginSessions(SessionManagerOperations sessions) {
    this.sessions = sessions;
  }

  public void signInBlogger(ServerHttpExchange exchange, Blogger blogger) {
    Session session = renew(exchange);
    User.unbind(session);
    Blogger.unbind(session);
    session.setAttribute(Blogger.AccountIdAttribute, blogger.getId());
  }

  private Session renew(ServerHttpExchange exchange) {
    Session previous = sessions.getSession(exchange, false);
    if (previous != null) {
      previous.invalidate();
    }
    return sessions.getSessionManager().createSession(exchange);
  }
}
