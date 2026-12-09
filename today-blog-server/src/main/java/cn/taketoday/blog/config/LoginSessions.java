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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;

import cn.taketoday.blog.problem.CommonProblems;
import cn.taketoday.blog.problem.ProblemException;
import infra.http.HttpHeaders;
import infra.session.Session;
import infra.session.SessionManager;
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

  public static final String BLOGGER_AUTHENTICATED = "bloggerAuthenticated";

  private static final String METHOD = "bloggerLoginMethod";

  private static final String USER_AGENT = "bloggerLoginUserAgent";

  private static final String IP_ADDRESS = "bloggerLoginIp";

  private final SessionManager sessions;

  public LoginSessions(SessionManager sessions) {
    this.sessions = sessions;
  }

  public void signInBlogger(ServerHttpExchange exchange, String method) {
    Session session = renew(exchange);
    session.setAttribute(METHOD, method);
    String agent = exchange.getHeader(HttpHeaders.USER_AGENT);
    if (agent != null) {
      session.setAttribute(USER_AGENT, agent.substring(0, Math.min(agent.length(), 512)));
    }
    session.setAttribute(IP_ADDRESS, exchange.getRemoteAddress());
    session.setAttribute(BLOGGER_AUTHENTICATED, Boolean.TRUE);
  }

  public List<SessionView> list(Session current) {
    return activeSessions().stream()
            .map(session -> new SessionView(managementId(session), session.getId().equals(current.getId()),
                    session.getCreationTime(), session.getLastAccessTime(), (String) session.getAttribute(METHOD),
                    (String) session.getAttribute(USER_AGENT), (String) session.getAttribute(IP_ADDRESS)))
            .sorted(Comparator.comparing(SessionView::current).reversed()
                    .thenComparing(SessionView::lastAccessAt, Comparator.reverseOrder()))
            .toList();
  }

  public void revoke(Session current, String id) {
    for (Session session : activeSessions()) {
      if (managementId(session).equals(id)) {
        if (session.getId().equals(current.getId())) {
          throw new ProblemException(CommonProblems.INVALID_REQUEST);
        }
        sessions.invalidateSession(session.getId());
        return;
      }
    }
    throw new ProblemException(CommonProblems.NOT_FOUND);
  }

  public void revokeOthers(Session current) {
    for (Session session : activeSessions()) {
      if (!session.getId().equals(current.getId())) {
        sessions.invalidateSession(session.getId());
      }
    }
  }

  private List<Session> activeSessions() {
    List<Session> active = new ArrayList<>();
    for (String id : sessions.getSessionIds()) {
      Session session = sessions.getSession(id);
      if (session != null && isBloggerAuthenticated(session)) {
        active.add(session);
      }
    }
    return active;
  }

  private static String managementId(Session session) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
              .digest(session.getId().getBytes(StandardCharsets.UTF_8)));
    }
    catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException(ex);
    }
  }

  public static boolean isBloggerAuthenticated(@Nullable Session session) {
    return session != null && !session.isExpired()
            && Boolean.TRUE.equals(session.getAttribute(BLOGGER_AUTHENTICATED));
  }

  private Session renew(ServerHttpExchange exchange) {
    Session previous = sessions.getSession(exchange, false);
    if (previous != null) {
      previous.invalidate();
    }
    return sessions.createSession(exchange);
  }

  public record SessionView(String id, boolean current, Instant createdAt, Instant lastAccessAt,
          @Nullable String method, @Nullable String userAgent, @Nullable String ipAddress) {
  }
}
