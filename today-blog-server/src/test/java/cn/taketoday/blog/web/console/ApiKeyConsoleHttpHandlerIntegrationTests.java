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

package cn.taketoday.blog.web.console;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;

import cn.taketoday.blog.model.ApiKey;
import cn.taketoday.blog.model.Blogger;
import cn.taketoday.blog.service.ApiKeyService;
import cn.taketoday.blog.service.BloggerService;
import cn.taketoday.blog.web.WebAPITest;
import infra.beans.factory.annotation.Autowired;
import infra.core.ParameterizedTypeReference;
import infra.http.MediaType;
import infra.jdbc.core.JdbcTemplate;
import infra.persistence.EntityManager;
import infra.session.SessionRepository;
import infra.test.web.mock.assertj.MockMvcTester;
import infra.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * API Key 管理接口的 HTTP 与数据库集成测试。
 */
@WebAPITest
@Transactional
class ApiKeyConsoleHttpHandlerIntegrationTests {

  @Autowired
  private MockMvcTester mvc;

  @Autowired
  private EntityManager entityManager;

  @Autowired
  private SessionRepository sessions;

  @Autowired
  private ApiKeyService service;

  @Autowired
  private BloggerService bloggers;

  @Autowired
  private JdbcTemplate jdbc;

  private Blogger owner;

  @Test
  void bloggerKeyCanAccessConsoleWithoutSessionPrivileges() {
    String value = service.createForBlogger("blogger", owner.getId()).value();
    mvc.get().uri("/api/console/api-keys").header("X-API-Key", value)
            .assertThat().hasStatusOk().bodyJson()
            .convertTo(new ParameterizedTypeReference<List<ApiKey>>() { })
            .satisfies(keys -> assertThat(keys).hasSize(1));
    mvc.get().uri("/api/auth/passkeys").header("X-API-Key", value).assertThat().hasStatus(404);
  }

  @Test
  void bearerAuthenticatesWithoutChangingExistingSessionAndRevocationTakesEffect() {
    String value = service.createForBlogger("request identity", owner.getId()).value();
    var session = sessions.retrieveSession("key");
    session.removeAttribute(Blogger.AccountIdAttribute);

    mvc.get().uri("/api/auth").header("Authorization", "Bearer " + value)
            .assertThat().hasStatusOk().bodyJson()
            .extractingPath("$.id").isEqualTo(owner.getId().intValue());
    assertThat(session.getAttribute(Blogger.AccountIdAttribute)).isNull();

    ApiKey key = service.findByBloggerId(owner.getId()).get(0);
    service.removeForBlogger(key.getId(), owner.getId(), false);
    mvc.get().uri("/api/auth").header("Authorization", "Bearer " + value)
            .assertThat().hasStatus(401);
  }

  @Test
  void explicitInvalidKeyCannotFallBackToLoggedInBlogger() {
    mvc.get().uri("/api/console/api-keys").header("X-API-Key", "tbk_invalid")
            .assertThat().hasStatus(401);
    mvc.get().uri("/api/console/api-keys").header("X-API-Key", "")
            .assertThat().hasStatus(401);
  }

  @Test
  void legacyUserKeyCannotAuthenticateEvenWithMatchingEmailAndBloggerSession() throws Exception {
    String value = "tbk_legacy_test";
    String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
            .digest(value.getBytes(StandardCharsets.UTF_8)));
    jdbc.update("insert into `user` (email, name) values (?, ?)", owner.getEmail(), owner.getName());
    jdbc.update("""
            insert into t_api_key (user_id, name, key_hash, created_at)
            select id, 'Legacy key', ?, current_timestamp from `user` where email = ?
            """, digest, owner.getEmail());
    mvc.get().uri("/api/console/api-keys").header("X-API-Key", value)
            .assertThat().hasStatus(401);
    mvc.get().uri("/api/auth").header("X-API-Key", value)
            .assertThat().hasStatus(401);
  }

  @Test
  void disabledBloggerKeyCannotAuthenticate() {
    String value = service.createForBlogger("disabled blogger key", owner.getId()).value();
    Blogger update = new Blogger(owner.getId());
    update.setAuthEnabled(false);
    entityManager.updateById(update);
    mvc.get().uri("/api/auth").header("X-API-Key", value).assertThat().hasStatus(401);
  }

  @BeforeEach
  void bindPersistedOwner() {
    owner = new Blogger();
    owner.setEmail("api-key-test@example.com");
    owner.setName("API Key test");
    entityManager.persist(owner);
    var session = sessions.retrieveSession("key");
    Blogger.unbind(session);
    session.setAttribute(Blogger.AccountIdAttribute, owner.getId());
  }

  @AfterEach
  void restoreAutoLoginBlogger() {
    var session = sessions.retrieveSession("key");
    session.removeAttribute(Blogger.AccountIdAttribute);
    new Blogger().bindTo(session);
    bloggers.setBlogger(null);
  }

  @Test
  void createListAndRevoke() {
    mvc.post().uri("/api/console/api-keys")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"automation\"}")
            .assertThat().hasStatus(201)
            .bodyJson().convertTo(ApiKeyConsoleHttpHandler.CreatedApiKey.class)
            .satisfies(created -> {
              assertThat(created.value()).startsWith("tbk_");
              assertThat(created.apiKey().getId()).isNotNull();
              assertThat(created.apiKey().getBloggerId()).isEqualTo(owner.getId());
              assertThat(created.apiKey().getKeyHash()).isNull();

              ApiKey stored = entityManager.findById(ApiKey.class, created.apiKey().getId());
              assertThat(stored).isNotNull();
              assertThat(stored.getKeyHash()).hasSize(64).isNotEqualTo(created.value());
              mvc.get().uri("/api/auth").header("X-API-Key", created.value())
                      .assertThat().hasStatusOk().bodyJson().extractingPath("$.id").isEqualTo(owner.getId());

              mvc.get().uri("/api/console/api-keys")
                      .assertThat().hasStatusOk()
                      .bodyJson().convertTo(new ParameterizedTypeReference<List<ApiKey>>() { })
                      .satisfies(keys -> {
                        assertThat(keys).hasSize(1);
                        assertThat(keys.get(0).getName()).isEqualTo("automation");
                        assertThat(keys.get(0).getKeyHash()).isNull();
                        assertThat(keys.get(0).getLastUsedAt()).isNotNull();
                      });

              mvc.post().uri("/api/console/api-keys/{id}/revoke", stored.getId())
                      .assertThat().hasStatus(204);
              assertThat(service.findActive(created.value())).isNull();
              assertThat(entityManager.findById(ApiKey.class, stored.getId()).getRevokedAt()).isNotNull();
            });
  }

  @Test
  void deleteRemovesOwnedKey() {
    ApiKeyService.CreatedApiKey created = service.createForBlogger("to delete", owner.getId());

    mvc.delete().uri("/api/console/api-keys/{id}", created.apiKey().getId())
            .assertThat().hasStatus(204);
    assertThat(entityManager.findById(ApiKey.class, created.apiKey().getId())).isNull();
  }

  @Test
  void blankNameIsRejected() {
    mvc.post().uri("/api/console/api-keys")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\" \"}")
            .assertThat().hasStatus(400);
    assertThat(service.findByBloggerId(owner.getId())).isEmpty();
  }

  @Test
  void otherOwnersKeysAreNeitherListedNorRevoked() {
    Blogger other = new Blogger();
    other.setEmail("other-api-key-test@example.com");
    entityManager.persist(other);
    ApiKeyService.CreatedApiKey created = service.createForBlogger("other owner", other.getId());

    mvc.get().uri("/api/console/api-keys")
            .assertThat().hasStatusOk()
            .bodyJson().convertTo(new ParameterizedTypeReference<List<ApiKey>>() { })
            .satisfies(keys -> assertThat(keys).isEmpty());
    mvc.post().uri("/api/console/api-keys/{id}/revoke", created.apiKey().getId())
            .assertThat().hasStatus(204);
    assertThat(entityManager.findById(ApiKey.class, created.apiKey().getId()).revoked()).isFalse();
    mvc.delete().uri("/api/console/api-keys/{id}", created.apiKey().getId())
            .assertThat().hasStatus(204);
    assertThat(entityManager.findById(ApiKey.class, created.apiKey().getId())).isNotNull();
  }
}
