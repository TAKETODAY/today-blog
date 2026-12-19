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

import org.junit.jupiter.api.Test;

import java.util.Set;

import cn.taketoday.blog.config.LoginSessions;
import cn.taketoday.blog.model.ApiKey;
import cn.taketoday.blog.model.Blogger;
import cn.taketoday.blog.model.enums.ApiKeyScope;
import cn.taketoday.blog.service.ApiKeyService;
import cn.taketoday.blog.service.BloggerService;
import infra.http.HttpHeaders;
import infra.session.Session;
import infra.web.mock.MockServerHttpExchange;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/13
 */
class AuthenticationResolverTests {

  private final ApiKeyService apiKeys = mock(ApiKeyService.class);

  private final BloggerService bloggers = mock(BloggerService.class);

  private final AuthenticationResolver authentications = new AuthenticationResolver(apiKeys, bloggers);

  @Test
  void browserSessionAndApiKeyRepresentTheSamePrincipal() {
    Blogger blogger = new Blogger(42);
    blogger.setEmail("blogger@example.test");
    ApiKey key = new ApiKey();
    key.setScopeValues("article:read");
    when(bloggers.findCurrentAccount()).thenReturn(blogger);
    when(apiKeys.findActive("test-key")).thenReturn(key);

    var browser = spy(new MockServerHttpExchange());
    Session session = mock(Session.class);
    when(session.getAttribute(LoginSessions.BLOGGER_AUTHENTICATED)).thenReturn(Boolean.TRUE);
    doReturn(session).when(browser).getSession(false);

    var api = new MockServerHttpExchange();
    api.request.addHeader(HttpHeaders.AUTHORIZATION, "bEaReR test-key");

    Authentication browserAuthentication = authentications.resolve(browser);
    Authentication apiAuthentication = authentications.resolve(api);

    var principal = new BloggerPrincipal("blogger@example.test");
    assertThat(browserAuthentication).isEqualTo(new SessionAuthentication(principal, session));
    assertThat(apiAuthentication).isEqualTo(new APIKeyAuthentication(principal, Set.of(ApiKeyScope.ARTICLE_READ)));
    assertThat(browserAuthentication.isAuthenticated()).isTrue();
    assertThat(apiAuthentication.isAuthenticated()).isTrue();
    assertThat(apiAuthentication.principal().getName()).isEqualTo("blogger@example.test");
  }

  @Test
  void reusesApiKeyAuthenticationAndNeverReadsTheBrowserSession() {
    Blogger blogger = new Blogger(42);
    ApiKey key = new ApiKey();
    when(bloggers.findCurrentAccount()).thenReturn(blogger);
    when(apiKeys.findActive("test-key")).thenReturn(key);
    var exchange = new MockServerHttpExchange() {
      @Override
      public Session getSession(boolean create) {
        throw new AssertionError("API Key authentication must not access the browser session");
      }
    };
    exchange.request.addHeader("X-API-Key", "test-key");

    Authentication authentication = authentications.resolve(exchange);

    assertThat(authentications.getLoggedInBlogger(exchange)).isSameAs(blogger);
    assertThat(authentications.resolve(exchange)).isSameAs(authentication);
    verify(apiKeys).findActive("test-key");
    verify(apiKeys).recordUse(key);
    verify(bloggers).findCurrentAccount();
  }

  @Test
  void anonymousRequestHasNoPrincipal() {
    var exchange = spy(new MockServerHttpExchange());
    doReturn(null).when(exchange).getSession(false);

    Authentication authentication = authentications.resolve(exchange);

    assertThat(authentication).isInstanceOf(AnonymousAuthentication.class);
    assertThat(authentication.principal()).isNull();
    assertThat(authentication.isAuthenticated()).isFalse();
    assertThat(authentications.resolve(exchange)).isSameAs(authentication);
    verify(exchange).getSession(false);
    verifyNoInteractions(apiKeys, bloggers);
  }

}
