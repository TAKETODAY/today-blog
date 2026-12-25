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

import infra.beans.factory.ObjectProvider;
import infra.beans.factory.SmartInitializingSingleton;
import infra.core.annotation.MergedAnnotations;
import infra.core.annotation.MergedAnnotations.SearchStrategy;
import infra.stereotype.Component;
import infra.web.handler.method.HandlerMethod;
import infra.web.handler.method.RequestMappingHandlerMapping;

/**
 * 在启动时校验已注册端点上的 API Key 授权声明。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/13
 */
@Component
final class ApiKeyAuthorizationConfigurationValidator implements SmartInitializingSingleton {

  private final ObjectProvider<RequestMappingHandlerMapping> mappings;

  ApiKeyAuthorizationConfigurationValidator(ObjectProvider<RequestMappingHandlerMapping> mappings) {
    this.mappings = mappings;
  }

  @Override
  public void afterSingletonsInstantiated() {
    mappings.stream().flatMap(mapping -> mapping.getHandlerMethods().values().stream())
            .forEach(ApiKeyAuthorizationConfigurationValidator::validate);
  }

  private static void validate(HandlerMethod handler) {
    AllowsApiKey permission = handler.getAnnotation(AllowsApiKey.class);
    if (permission == null) {
      return;
    }
    if (permission.value().length == 0) {
      throw new IllegalStateException("@AllowsApiKey must declare at least one scope: " + handler);
    }
    boolean protectedByBlogger = handler.isAnnotationPresent(RequiresBlogger.class)
            || MergedAnnotations.from(handler.getBeanType(), SearchStrategy.TYPE_HIERARCHY).isPresent(RequiresBlogger.class);
    if (!protectedByBlogger || handler.isAnnotationPresent(NotRequiresBlogger.class)) {
      throw new IllegalStateException("@AllowsApiKey requires @RequiresBlogger protection: " + handler);
    }
  }

}
