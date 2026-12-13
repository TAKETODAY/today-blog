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

package cn.taketoday.blog.web.interceptor;

import org.jspecify.annotations.Nullable;

import java.util.Arrays;

import cn.taketoday.blog.problem.CommonProblems;
import cn.taketoday.blog.problem.ProblemException;
import cn.taketoday.blog.web.security.APIKeyAuthentication;
import cn.taketoday.blog.web.security.Authentication;
import cn.taketoday.blog.web.security.AuthenticationResolver;
import cn.taketoday.blog.web.security.SessionAuthentication;
import infra.aot.hint.MemberCategory;
import infra.aot.hint.annotation.RegisterReflection;
import infra.web.HandlerInterceptor;
import infra.web.InterceptorChain;
import infra.web.ServerHttpExchange;
import infra.web.handler.method.HandlerMethod;
import infra.web.resource.ResourceHttpRequestHandler;

/**
 * 对需要博主权限的请求执行授权检查。
 * 默认接受已认证的浏览器会话，方法可通过 {@link AllowsApiKey} 允许 API Key 访问。
 * 匿名访问受保护的静态资源返回 404，其余受保护请求返回 401。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 2018-09-16 21:38
 */
@RegisterReflection(memberCategories = MemberCategory.INVOKE_DECLARED_CONSTRUCTORS)
final class BloggerAuthorizationInterceptor implements HandlerInterceptor {

  private final AuthenticationResolver authentications;

  BloggerAuthorizationInterceptor(AuthenticationResolver authentications) {
    this.authentications = authentications;
  }

  @Override
  public @Nullable Object intercept(ServerHttpExchange exchange, InterceptorChain chain) throws Exception {
    Authentication authentication = authentications.resolve(exchange);
    if (authentication instanceof SessionAuthentication browser) {
      browser.session().updateLastAccessTime();
      return chain.proceed(exchange);
    }
    if (authentication instanceof APIKeyAuthentication key) {
      HandlerMethod handler = HandlerMethod.resolve(chain.getHandler());
      AllowsApiKey permission = handler != null ? handler.getAnnotation(AllowsApiKey.class) : null;
      if (permission == null || permission.value().length == 0
              || !key.scopes().containsAll(Arrays.asList(permission.value()))) {
        throw new ProblemException(CommonProblems.ACCESS_DENIED);
      }
      return chain.proceed(exchange);
    }
    if (chain.unwrapHandler() instanceof ResourceHttpRequestHandler) {
      throw new ProblemException(CommonProblems.NOT_FOUND);
    }
    throw new ProblemException(CommonProblems.AUTH_REQUIRED);
  }

}
