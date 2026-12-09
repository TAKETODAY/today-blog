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

import java.nio.file.Path;
import java.time.Instant;

import infra.session.DefaultSessionManager;
import infra.session.FileSessionPersister;
import infra.session.InMemorySessionRepository;
import infra.session.PersistenceSessionRepository;
import infra.session.SecureRandomSessionIdGenerator;
import infra.session.Session;
import infra.session.SessionEventDispatcher;

import static org.assertj.core.api.Assertions.assertThat;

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
    var logins = new LoginSessions(manager);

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
}
