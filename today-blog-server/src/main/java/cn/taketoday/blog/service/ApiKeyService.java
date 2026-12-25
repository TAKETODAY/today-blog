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

import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import cn.taketoday.blog.model.ApiKey;
import cn.taketoday.blog.model.enums.ApiKeyScope;
import infra.persistence.EntityManager;
import infra.stereotype.Service;
import infra.transaction.annotation.Transactional;
import infra.util.StringUtils;

/**
 * API Key 创建、验证和撤销服务。
 */
@Service
public class ApiKeyService {

  private static final String PREFIX = "tbk_";

  private static final SecureRandom RANDOM = new SecureRandom();

  private final EntityManager entityManager;

  public ApiKeyService(EntityManager entityManager) {
    this.entityManager = entityManager;
  }

  @Transactional
  public CreatedApiKey create(String name, Set<ApiKeyScope> scopes) {
    if (scopes.isEmpty()) {
      throw new IllegalArgumentException("At least one API Key scope is required");
    }
    ApiKey apiKey = new ApiKey();
    String value = PREFIX + UUID.randomUUID().toString().replace("-", "")
            + Long.toUnsignedString(RANDOM.nextLong(), 36);

    apiKey.setName(name);
    apiKey.setKeyHash(hash(value));
    apiKey.setScopeValues(ApiKeyScope.encode(scopes));
    apiKey.setCreatedAt(Instant.now());
    entityManager.persist(apiKey);
    return new CreatedApiKey(apiKey, value);
  }

  public @Nullable ApiKey findActive(@Nullable String value) {
    if (StringUtils.isBlank(value)) {
      return null;
    }
    ApiKey apiKey = entityManager.findFirst(ApiKey.class, Map.of("keyHash", hash(value)));
    if (apiKey == null || apiKey.revoked()) {
      return null;
    }
    return apiKey;
  }

  public void recordUse(ApiKey apiKey) {
    ApiKey update = new ApiKey();
    update.setId(apiKey.getId());
    Instant now = Instant.now();
    update.setLastUsedAt(now);
    entityManager.updateById(update);
    apiKey.setLastUsedAt(now);
  }

  public List<ApiKey> list() {
    return entityManager.find(ApiKey.class);
  }

  @Transactional
  public void remove(long id, boolean delete) {
    ApiKey key = entityManager.findById(ApiKey.class, id);
    if (key != null) {
      if (delete) {
        entityManager.delete(ApiKey.class, id);
      }
      else if (!key.revoked()) {
        key.setRevokedAt(Instant.now());
        entityManager.updateById(key);
      }
    }
  }

  public static @Nullable String extractValue(@Nullable String authorization, @Nullable String apiKey) {
    if (StringUtils.hasText(apiKey)) {
      return apiKey;
    }
    if (authorization != null && authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
      return authorization.substring(7).trim();
    }
    return null;
  }

  private static String hash(String value) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
              .digest(value.getBytes(StandardCharsets.UTF_8)));
    }
    catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 is unavailable", ex);
    }
  }

  public record CreatedApiKey(ApiKey apiKey, String value) {
  }
}
