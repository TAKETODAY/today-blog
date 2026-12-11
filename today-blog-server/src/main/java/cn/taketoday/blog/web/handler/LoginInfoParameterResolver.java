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
import cn.taketoday.blog.config.BloggerIdentityResolver;
import cn.taketoday.blog.model.Blogger;
import cn.taketoday.blog.web.LoginInfo;
import infra.stereotype.Component;
import infra.web.ServerHttpExchange;
import infra.web.handler.method.HandlerParameter;
import infra.web.handler.method.ParameterResolvingStrategy;

/**
 * 登录信息参数解析
 * <p>
 * <ul>
 *   <li>{@code Blogger} 需要博主身份。</li>
 *   <li>{@code @Nullable Blogger} 和 {@code LoginInfo} 支持匿名请求。</li>
 * </ul>
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 2019-07-25 00:56
 */
@Component
class LoginInfoParameterResolver implements ParameterResolvingStrategy {

  private final BloggerIdentityResolver identities;

  LoginInfoParameterResolver(BloggerIdentityResolver identities) {
    this.identities = identities;
  }

  @Override
  public boolean supportsParameter(HandlerParameter parameter) {
    return parameter.is(Blogger.class)
            || parameter.is(LoginInfo.class);
  }

  @Override
  public @Nullable Object resolveArgument(ServerHttpExchange context, HandlerParameter parameter) {
    LoginInfo identity = identities.resolve(context);
    if (parameter.is(LoginInfo.class)) {
      return identity;
    }
    Blogger value = identity.getBlogger();
    if (value != null || parameter.isNotRequired()) {
      return value;
    }
    throw new UnauthorizedException();
  }

}
