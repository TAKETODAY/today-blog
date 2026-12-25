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

import cn.taketoday.blog.BlogConstant;
import cn.taketoday.blog.config.BlogConfig;
import cn.taketoday.blog.web.Pageable;
import cn.taketoday.blog.web.security.AuthenticationResolver;
import infra.stereotype.Component;
import infra.util.Assert;
import infra.web.ServerHttpExchange;
import infra.web.handler.method.HandlerParameter;
import infra.web.handler.method.ParameterResolvingStrategy;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 2019-07-25 01:12
 */
@Component
public class PageableMethodArgumentResolver implements ParameterResolvingStrategy {

  private final BlogConfig blogConfig;

  private final AuthenticationResolver authenticationResolver;

  private String pageRequestParameterName = BlogConstant.PARAMETER_CURRENT;

  private String pageSizeRequestParameterName = BlogConstant.PARAMETER_SIZE;

  public PageableMethodArgumentResolver(BlogConfig blogConfig, AuthenticationResolver authenticationResolver) {
    Assert.notNull(blogConfig, "BlogConfig is required");
    Assert.notNull(authenticationResolver, "AuthenticationResolver is required");
    this.blogConfig = blogConfig;
    this.authenticationResolver = authenticationResolver;
  }

  public void setPageRequestParameterName(@Nullable String pageRequestParameterName) {
    this.pageRequestParameterName = pageRequestParameterName == null ? BlogConstant.PARAMETER_CURRENT : pageRequestParameterName;
  }

  public void setPageSizeRequestParameterName(@Nullable String pageSizeRequestParameterName) {
    this.pageSizeRequestParameterName = pageSizeRequestParameterName == null ? BlogConstant.PARAMETER_SIZE : pageSizeRequestParameterName;
  }

  @Override
  public boolean supportsParameter(HandlerParameter parameter) {
    return parameter.isAssignableTo(Pageable.class);
  }

  @Override
  public Object resolveArgument(ServerHttpExchange exchange, HandlerParameter parameter) {
    return new LazyPageable(blogConfig, authenticationResolver, exchange, pageRequestParameterName, pageSizeRequestParameterName);
  }

}
