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

package cn.taketoday.blog.web;

import cn.taketoday.blog.config.LoginSessions;
import cn.taketoday.blog.model.Blogger;
import cn.taketoday.blog.service.BloggerService;
import infra.context.annotation.Bean;
import infra.context.annotation.Configuration;
import infra.persistence.EntityManager;
import infra.session.HeaderSessionIdResolver;
import infra.session.InMemorySessionRepository;
import infra.session.Session;
import infra.session.SessionEventDispatcher;
import infra.session.SessionIdGenerator;
import infra.session.SessionIdResolver;
import infra.session.SessionListener;
import infra.session.SessionRepository;
import infra.sql.init.dependency.DependsOnDatabaseInitialization;
import infra.stereotype.Component;
import infra.test.web.mock.setup.ConfigurableMockMvcBuilder;
import infra.webmvc.test.config.MockMvcBuilderCustomizer;

import static infra.test.web.mock.request.MockMvcRequestBuilders.get;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 3.2 2026/3/7 22:06
 */
@Configuration
public class SessionConfig implements MockMvcBuilderCustomizer {

  @Bean
  static SessionIdResolver sessionIdResolver() {
    return SessionIdResolver.authenticationInfo();
  }

  @Component
  static SessionListener authSessionListener() {
    return new SessionListener() {

      @Override
      public void sessionCreated(Session session) {
        if ("key".equals(session.getId())) {
          session.setAttribute(LoginSessions.BLOGGER_AUTHENTICATED, Boolean.TRUE);
        }
      }
    };
  }

  @Bean
  @DependsOnDatabaseInitialization
  public SessionRepository sessionRepository(SessionEventDispatcher eventDispatcher, SessionIdGenerator idGenerator,
          BloggerService bloggers, EntityManager entities) {
    if (bloggers.findCurrentAccount() == null) {
      Blogger blogger = new Blogger();
      blogger.setName("Test blogger");
      blogger.setEmail("blogger@example.test");
      entities.persist(blogger);
    }
    return new InMemorySessionRepository(eventDispatcher, idGenerator) {

      @Override
      public Session retrieveSession(String id) {
        Session session = super.retrieveSession(id);
        if (session == null) {
          session = createSession(id);
          saveOrUpdate(session);
        }
        return session;
      }
    };
  }

  @Override
  public void customize(ConfigurableMockMvcBuilder<?> builder) {
    builder.defaultRequest(get("/")
            .header(HeaderSessionIdResolver.HEADER_AUTHENTICATION_INFO, "key"));

  }
}
