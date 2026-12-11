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

package cn.taketoday.blog.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;

import cn.taketoday.blog.event.BloggerLoginEvent;
import cn.taketoday.blog.model.Mail;
import cn.taketoday.blog.model.enums.MailStatus;
import cn.taketoday.blog.service.LoginMailListener;
import cn.taketoday.blog.service.MailService;
import freemarker.template.Configuration;
import infra.context.ApplicationEventPublisher;
import infra.context.annotation.AnnotationConfigApplicationContext;
import infra.http.HttpHeaders;
import infra.persistence.EntityManager;
import infra.session.DefaultSessionManager;
import infra.session.FileSessionPersister;
import infra.session.InMemorySessionRepository;
import infra.session.PersistenceSessionRepository;
import infra.session.SecureRandomSessionIdGenerator;
import infra.session.Session;
import infra.session.SessionEventDispatcher;
import infra.session.SessionManager;
import infra.web.ServerHttpExchange;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/09
 */
class LoginSessionsTests {

  @TempDir
  Path directory;

  @Test
  void listsAndRevokesPersistedSessionsWithoutExtendingIdleTime() throws Exception {
    var original = new InMemorySessionRepository(new SessionEventDispatcher(), new SecureRandomSessionIdGenerator());
    var files = new FileSessionPersister(original);
    files.setDirectory(directory.toFile());
    Session saved = original.createSession();
    original.saveOrUpdate(saved);
    saved.setAttribute(LoginSessions.BLOGGER_AUTHENTICATED, true);
    Instant lastAccess = Instant.now().minusSeconds(60);
    saved.setLastAccessTime(lastAccess);
    files.persist(saved);

    var dispatcher = new SessionEventDispatcher();
    var memory = new InMemorySessionRepository(dispatcher, new SecureRandomSessionIdGenerator());
    var restoredFiles = new FileSessionPersister(memory);
    restoredFiles.setDirectory(directory.toFile());
    var repository = new PersistenceSessionRepository(restoredFiles, memory);
    dispatcher.addSessionListeners(repository.createDestructionCallback());
    var manager = new DefaultSessionManager(repository, null);
    var logins = new LoginSessions(manager, mock(ApplicationEventPublisher.class));

    var current = repository.createSession();
    current.setAttribute(LoginSessions.BLOGGER_AUTHENTICATED, true);
    repository.saveOrUpdate(current);

    var listed = logins.list(current);
    assertThat(listed).hasSize(2);
    assertThat(listed.get(1).lastAccessAt()).isEqualTo(lastAccess);
    assertThat(listed.get(1).id()).isNotEqualTo(saved.getId());
    logins.revoke(current, listed.get(1).id());
    assertThat(repository.retrieveSession(saved.getId())).isNull();
    assertThat(restoredFiles.contains(saved.getId())).isFalse();
    assertThat(logins.list(current)).hasSize(1);
  }

  @Test
  void publishesLoginEventAfterSessionAuthentication() {
    var repository = new InMemorySessionRepository(new SessionEventDispatcher(), new SecureRandomSessionIdGenerator());
    Session session = repository.createSession();
    var manager = mock(SessionManager.class);
    var exchange = mock(ServerHttpExchange.class);
    when(manager.createSession(exchange)).thenReturn(session);
    when(exchange.getRemoteIp()).thenReturn("192.0.2.1");
    when(exchange.getHeader(HttpHeaders.USER_AGENT)).thenReturn("a".repeat(600));
    var publisher = mock(ApplicationEventPublisher.class);
    doAnswer(invocation -> {
      assertThat(LoginSessions.isBloggerAuthenticated(session)).isTrue();
      return null;
    }).when(publisher).publishEvent(any(BloggerLoginEvent.class));

    new LoginSessions(manager, publisher).signInBlogger(exchange, "password", "blogger@example.test");

    var captor = ArgumentCaptor.forClass(BloggerLoginEvent.class);
    verify(publisher).publishEvent(captor.capture());
    var event = captor.getValue();
    assertThat(event.getEmail()).isEqualTo("blogger@example.test");
    assertThat(event.getMethod()).isEqualTo("password");
    assertThat(event.getLoginTime()).isEqualTo(session.getCreationTime());
    assertThat(event.getIpAddress()).isEqualTo("192.0.2.1");
    assertThat(event.getUserAgent()).isEqualTo("a".repeat(512));
  }

  @Test
  void loginEventQueuesRenderedMail() {
    var repository = new InMemorySessionRepository(new SessionEventDispatcher(), new SecureRandomSessionIdGenerator());
    Session session = repository.createSession();
    var manager = mock(SessionManager.class);
    var exchange = mock(ServerHttpExchange.class);
    when(manager.createSession(exchange)).thenReturn(session);
    when(exchange.getRemoteIp()).thenReturn("192.0.2.1");
    when(exchange.getHeader(HttpHeaders.USER_AGENT)).thenReturn("Browser <test>");
    var entities = mock(EntityManager.class);
    var configuration = new Configuration(Configuration.VERSION_2_3_31);
    configuration.setClassLoaderForTemplateLoading(getClass().getClassLoader(), "templates");
    configuration.setDefaultEncoding("UTF-8");

    try (var context = new AnnotationConfigApplicationContext()) {
      context.registerBean(LoginMailListener.class, () -> new LoginMailListener(new MailService(entities, configuration)));
      context.refresh();
      new LoginSessions(manager, context).signInBlogger(exchange, "password", "blogger@example.test");
    }

    var captor = ArgumentCaptor.forClass(Mail.class);
    verify(entities).persist(captor.capture());
    Mail mail = captor.getValue();
    assertThat(mail.getTo()).isEqualTo("blogger@example.test");
    assertThat(mail.getStatus()).isEqualTo(MailStatus.PENDING);
    assertThat(mail.getContent()).contains("登录方式：密码", session.getCreationTime().toString(),
            "192.0.2.1", "Browser &lt;test&gt;").doesNotContain("Browser <test>", session.getId());
  }

  @Test
  void keepsSessionAuthenticatedWhenLoginMailCannotBeQueued() {
    var repository = new InMemorySessionRepository(new SessionEventDispatcher(), new SecureRandomSessionIdGenerator());
    Session session = repository.createSession();
    var manager = mock(SessionManager.class);
    var exchange = mock(ServerHttpExchange.class);
    when(manager.createSession(exchange)).thenReturn(session);
    when(exchange.getRemoteIp()).thenReturn("192.0.2.1");
    var mail = mock(MailService.class);
    var model = Map.<String, Object>of("method", "passkey", "loginTime", session.getCreationTime().toString(),
            "ip", "192.0.2.1", "userAgent", "");
    doThrow(new IllegalStateException("Mail queue unavailable"))
            .when(mail).sendTemplateMail("blogger@example.test", "博客后台登录提醒", model, "mail/login.ftl");

    try (var context = new AnnotationConfigApplicationContext()) {
      context.registerBean(LoginMailListener.class, () -> new LoginMailListener(mail));
      context.refresh();
      new LoginSessions(manager, context).signInBlogger(exchange, "passkey", "blogger@example.test");
    }

    assertThat(LoginSessions.isBloggerAuthenticated(session)).isTrue();
    verify(mail).sendTemplateMail("blogger@example.test", "博客后台登录提醒", model, "mail/login.ftl");
  }

  @Test
  void skipsLoginMailWithoutAnEmailAddress() {
    var repository = new InMemorySessionRepository(new SessionEventDispatcher(), new SecureRandomSessionIdGenerator());
    Session session = repository.createSession();
    var manager = mock(SessionManager.class);
    var exchange = mock(ServerHttpExchange.class);
    when(manager.createSession(exchange)).thenReturn(session);
    var mail = mock(MailService.class);

    try (var context = new AnnotationConfigApplicationContext()) {
      context.registerBean(LoginMailListener.class, () -> new LoginMailListener(mail));
      context.refresh();
      new LoginSessions(manager, context).signInBlogger(exchange, "passkey", null);
    }

    assertThat(LoginSessions.isBloggerAuthenticated(session)).isTrue();
    verifyNoInteractions(mail);
  }
}
