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

package cn.taketoday.blog.web.handler;

import org.jspecify.annotations.Nullable;

import cn.taketoday.blog.UnauthorizedException;
import cn.taketoday.blog.web.security.Authentication;
import cn.taketoday.blog.web.security.AuthenticationResolver;
import cn.taketoday.blog.web.security.BloggerPrincipal;
import infra.stereotype.Component;
import infra.web.ServerHttpExchange;
import infra.web.handler.method.HandlerParameter;
import infra.web.handler.method.ParameterResolvingStrategy;

/**
 * 博主身份与账号参数解析。
 * <p>
 * <ul>
 *   <li>{@code BloggerPrincipal} 和 {@code Blogger} 默认要求已认证。</li>
 *   <li>标记为可空的参数允许匿名请求。</li>
 * </ul>
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 2019-07-25 00:56
 */
@Component
class AuthenticationParameterResolver implements ParameterResolvingStrategy {

  private final AuthenticationResolver authentications;

  AuthenticationParameterResolver(AuthenticationResolver authentications) {
    this.authentications = authentications;
  }

  @Override
  public boolean supportsParameter(HandlerParameter parameter) {
    return parameter.is(Authentication.class)
            || parameter.is(BloggerPrincipal.class);
  }

  @Override
  public @Nullable Object resolveArgument(ServerHttpExchange context, HandlerParameter parameter) {
    Object value = parameter.is(BloggerPrincipal.class)
            ? authentications.resolve(context).principal()
            : authentications.resolve(context);
    if (value != null || parameter.isNotRequired()) {
      return value;
    }
    throw new UnauthorizedException();
  }

}
