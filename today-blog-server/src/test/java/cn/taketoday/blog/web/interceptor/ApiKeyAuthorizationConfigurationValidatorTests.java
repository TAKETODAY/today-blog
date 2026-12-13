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

import org.junit.jupiter.api.Test;

import java.util.Map;

import infra.beans.factory.support.StaticListableBeanFactory;
import infra.web.handler.method.HandlerMethod;
import infra.web.handler.method.RequestMappingHandlerMapping;
import infra.web.handler.method.RequestMappingInfo;

import static cn.taketoday.blog.model.enums.ApiKeyScope.ARTICLE_READ;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/13
 */
class ApiKeyAuthorizationConfigurationValidatorTests {

  @Test
  void acceptsClassOrMethodProtection() throws Exception {
    var classProtected = validator(new ProtectedEndpoints(), "read");
    var methodProtected = validator(new Endpoints(), "protectedRead");

    assertThatCode(classProtected::afterSingletonsInstantiated).doesNotThrowAnyException();
    assertThatCode(methodProtected::afterSingletonsInstantiated).doesNotThrowAnyException();
  }

  @Test
  void rejectsEmptyScopes() throws Exception {
    var validator = validator(new ProtectedEndpoints(), "emptyScopes");

    assertThatIllegalStateException().isThrownBy(validator::afterSingletonsInstantiated)
            .withMessageContaining("must declare at least one scope");
  }

  @Test
  void rejectsMissingOrExcludedProtection() throws Exception {
    var missing = validator(new Endpoints(), "unprotectedRead");
    var excluded = validator(new ProtectedEndpoints(), "excludedRead");

    assertThatIllegalStateException().isThrownBy(missing::afterSingletonsInstantiated)
            .withMessageContaining("requires @RequiresBlogger protection");
    assertThatIllegalStateException().isThrownBy(excluded::afterSingletonsInstantiated)
            .withMessageContaining("requires @RequiresBlogger protection");
  }

  private static ApiKeyAuthorizationConfigurationValidator validator(Object controller, String method) throws Exception {
    var mapping = mock(RequestMappingHandlerMapping.class);
    when(mapping.getHandlerMethods()).thenReturn(Map.of(
            RequestMappingInfo.paths("/test").build(), new HandlerMethod(controller, method)));
    var beans = new StaticListableBeanFactory(Map.of("mapping", mapping));
    return new ApiKeyAuthorizationConfigurationValidator(beans.getBeanProvider(RequestMappingHandlerMapping.class));
  }

  @RequiresBlogger
  private static class ProtectedEndpoints {

    @AllowsApiKey(ARTICLE_READ)
    public void read() {
    }

    @AllowsApiKey({})
    public void emptyScopes() {
    }

    @NotRequiresBlogger
    @AllowsApiKey(ARTICLE_READ)
    public void excludedRead() {
    }

  }

  private static class Endpoints {

    @RequiresBlogger
    @AllowsApiKey(ARTICLE_READ)
    public void protectedRead() {
    }

    @AllowsApiKey(ARTICLE_READ)
    public void unprotectedRead() {
    }

  }

}
