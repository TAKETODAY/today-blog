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

/**
 * 当前请求的认证结果。
 * <p>匿名请求由 {@link AnonymousAuthentication} 表示。通过浏览器会话认证时，
 * 结果为 {@link SessionAuthentication}；通过 API Key 认证时，结果为 {@link APIKeyAuthentication}。
 * 两种认证方式可以对应同一个博主主体，端点仍需按认证方式和所需权限决定是否放行。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/13
 */
public sealed interface Authentication permits AnonymousAuthentication, APIKeyAuthentication, SessionAuthentication {

  /**
   * 返回当前请求所代表的博主主体。
   *
   * @return 已认证的博主主体；匿名请求返回 {@code null}
   */
  @Nullable
  BloggerPrincipal principal();

  /**
   * 判断当前请求是否已通过浏览器会话或 API Key 认证。
   *
   * @return {@link #principal()} 非空时返回 {@code true}，否则返回 {@code false}
   */
  default boolean isAuthenticated() {
    return principal() != null;
  }

}
