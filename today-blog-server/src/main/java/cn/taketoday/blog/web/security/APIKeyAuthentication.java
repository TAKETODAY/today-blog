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

import java.util.Set;

import cn.taketoday.blog.model.enums.ApiKeyScope;

/**
 * 表示通过 API Key 认证的请求。
 *
 * @param principal 已认证的博主主体
 * @param scopes 此 API Key 授予的权限范围，保存为不可修改的集合
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/13
 */
public record APIKeyAuthentication(BloggerPrincipal principal, Set<ApiKeyScope> scopes) implements Authentication {

  public APIKeyAuthentication {
    scopes = Set.copyOf(scopes);
  }

}
