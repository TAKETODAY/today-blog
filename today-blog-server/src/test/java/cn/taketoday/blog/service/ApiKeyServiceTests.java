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

package cn.taketoday.blog.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import cn.taketoday.blog.model.ApiKey;
import infra.persistence.EntityManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * API Key 创建、认证和撤销的单元测试。
 */
class ApiKeyServiceTests {

  private final EntityManager entities = mock(EntityManager.class);
  private final ApiKeyService service = new ApiKeyService(entities);

  @Test
  void createStoresDigestAndReturnsDistinctSecrets() throws Exception {
    ApiKeyService.CreatedApiKey first = service.createForBlogger("automation", 42);
    ApiKeyService.CreatedApiKey second = service.createForBlogger("automation", 42);

    assertThat(first.value()).startsWith("tbk_").isNotEqualTo(second.value());
    assertThat(first.apiKey().getBloggerId()).isEqualTo(42);
    assertThat(first.apiKey().getName()).isEqualTo("automation");
    assertThat(first.apiKey().getCreatedAt()).isNotNull();
    assertThat(first.apiKey().getKeyHash()).isEqualTo(digest(first.value()))
            .isNotEqualTo(first.value());
    assertThat(first.apiKey().getLastUsedAt()).isNull();
    assertThat(first.apiKey().revoked()).isFalse();
    verify(entities).persist(first.apiKey());
    verify(entities).persist(second.apiKey());
  }

  @Test
  void listIsRestrictedToOwner() {
    List<ApiKey> keys = List.of(key());
    when(entities.find(ApiKey.class, Map.of("bloggerId", 42))).thenReturn(keys);

    assertThat(service.findByBloggerId(42)).isSameAs(keys);
    verify(entities).find(ApiKey.class, Map.of("bloggerId", 42));
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = { " ", "\t\n" })
  void emptyCredentialsDoNotQueryStorage(String value) {
    assertThat(service.findActive(value)).isNull();
    verifyNoInteractions(entities);
  }

  @Test
  void unknownKeyIsRejected() {
    assertThat(service.findActive("tbk_unknown")).isNull();
    verify(entities, never()).updateById(any(ApiKey.class));
  }

  @Test
  void revokedKeyIsRejected() throws Exception {
    ApiKey key = key();
    key.setRevokedAt(Instant.now());
    stubKey(key);

    assertThat(service.findActive("tbk_secret")).isNull();
    verify(entities, never()).updateById(any(ApiKey.class));
  }

  @Test
  void recordsKeyUsageWithoutOverwritingOtherFields() {
    ApiKey key = key();
    service.recordUse(key);
    assertThat(key.getLastUsedAt()).isNotNull();
    verify(entities).updateById(org.mockito.ArgumentMatchers.argThat((ApiKey update) ->
            update.getId().equals(key.getId()) && update.getLastUsedAt().equals(key.getLastUsedAt())
                    && update.getRevokedAt() == null && update.getKeyHash() == null));
  }

  @Test
  void revokedKeyFailsOnNextAuthentication() throws Exception {
    ApiKey key = key();
    stubKey(key);
    when(entities.findById(ApiKey.class, 7L)).thenReturn(key);
    assertThat(service.findActive("tbk_secret")).isSameAs(key);
    service.removeForBlogger(7L, 42, false);
    assertThat(key.getRevokedAt()).isNotNull();
    assertThat(service.findActive("tbk_secret")).isNull();
  }

  @Test
  void otherBloggerCannotRevokeKey() {
    ApiKey key = key();
    when(entities.findById(ApiKey.class, 7L)).thenReturn(key);

    service.removeForBlogger(7L, 99, false);

    assertThat(key.revoked()).isFalse();
    verify(entities, never()).updateById(any(ApiKey.class));
  }

  @Test
  void repeatedRevocationPreservesTimestamp() {
    ApiKey key = key();
    Instant revokedAt = Instant.parse("2026-01-01T00:00:00Z");
    key.setRevokedAt(revokedAt);
    when(entities.findById(ApiKey.class, 7L)).thenReturn(key);

    service.removeForBlogger(7L, 42, false);

    assertThat(key.getRevokedAt()).isEqualTo(revokedAt);
    verify(entities, never()).updateById(any(ApiKey.class));
  }

  @Test
  void missingKeyRevocationIsNoOp() {
    service.removeForBlogger(7L, 42, false);
    verify(entities, never()).updateById(any(ApiKey.class));
  }

  @Test
  void deleteRemovesOwnedKey() {
    ApiKey key = key();
    when(entities.findById(ApiKey.class, 7L)).thenReturn(key);

    service.removeForBlogger(7L, 42, true);

    verify(entities).delete(ApiKey.class, 7L);
  }

  @Test
  void otherBloggerCannotDeleteKey() {
    ApiKey key = key();
    when(entities.findById(ApiKey.class, 7L)).thenReturn(key);

    service.removeForBlogger(7L, 99, true);

    verify(entities, never()).delete(ApiKey.class, 7L);
  }

  @Test
  void headersSupportBearerAndExplicitKeyPrecedence() {
    assertThat(ApiKeyService.extractValue("bEaReR  tbk_secret  ", null)).isEqualTo("tbk_secret");
    assertThat(ApiKeyService.extractValue("Bearer tbk_bearer", "tbk_header")).isEqualTo("tbk_header");
    assertThat(ApiKeyService.extractValue("Bearer tbk_bearer", " ")).isEqualTo("tbk_bearer");
    assertThat(ApiKeyService.extractValue("Basic credentials", null)).isNull();
    assertThat(ApiKeyService.extractValue(null, null)).isNull();
  }

  private void stubKey(ApiKey key) throws Exception {
    when(entities.findFirst(ApiKey.class, Map.of("keyHash", digest("tbk_secret")))).thenReturn(key);
  }

  private static ApiKey key() {
    ApiKey key = new ApiKey();
    key.setId(7L);
    key.setBloggerId(42);
    return key;
  }

  private static String digest(String value) throws Exception {
    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
            .digest(value.getBytes(StandardCharsets.UTF_8)));
  }
}
