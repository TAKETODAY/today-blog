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

package cn.taketoday.blog.event;

import org.jspecify.annotations.Nullable;

import java.time.Instant;

import lombok.Getter;

/**
 * 博主登录成功并建立认证会话后发布的事件。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/11
 */
@Getter
public final class BloggerLoginEvent extends BlogApplicationEvent {

  private final @Nullable String email;

  private final String method;

  private final Instant loginTime;

  private final @Nullable String ipAddress;

  private final @Nullable String userAgent;

  public BloggerLoginEvent(Object source, @Nullable String email, String method, Instant loginTime,
          @Nullable String ipAddress, @Nullable String userAgent) {
    super(source);
    this.email = email;
    this.method = method;
    this.loginTime = loginTime;
    this.ipAddress = ipAddress;
    this.userAgent = userAgent;
  }
}
