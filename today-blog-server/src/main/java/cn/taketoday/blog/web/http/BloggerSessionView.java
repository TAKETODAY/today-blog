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

package cn.taketoday.blog.web.http;

import org.jspecify.annotations.Nullable;

import cn.taketoday.blog.model.Blogger;

/**
 * 后台登录响应，仅包含可公开给当前会话的博主资料。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/08
 */
public record BloggerSessionView(int id, boolean blogger, boolean bloggerAccount, @Nullable String name,
        @Nullable String email, @Nullable String avatar, @Nullable String introduce) {

  public static BloggerSessionView from(Blogger account) {
    return new BloggerSessionView(account.getId(), true, true,
            account.getName(), account.getEmail(), account.getImage(), account.getIntroduce());
  }
}
