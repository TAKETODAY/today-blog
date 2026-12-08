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
import java.util.Objects;
import java.util.UUID;

import cn.taketoday.blog.model.ApiKey;
import infra.persistence.EntityManager;
import infra.stereotype.Service;
import infra.transaction.annotation.Transactional;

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
  public CreatedApiKey createForBlogger(String name, int bloggerId) {
    ApiKey apiKey = new ApiKey();
    apiKey.setBloggerId(bloggerId);
    String value = PREFIX + UUID.randomUUID().toString().replace("-", "")
            + Long.toUnsignedString(RANDOM.nextLong(), 36);

    apiKey.setName(name);
    apiKey.setKeyHash(hash(value));
    apiKey.setCreatedAt(Instant.now());
    entityManager.persist(apiKey);
    return new CreatedApiKey(apiKey, value);
  }

  public @Nullable ApiKey findActive(@Nullable String value) {
    if (value == null || value.isBlank()) {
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

  public List<ApiKey> findByBloggerId(int bloggerId) {
    return entityManager.find(ApiKey.class, Map.of("bloggerId", bloggerId));
  }

  @Transactional
  public void removeForBlogger(long id, int bloggerId, boolean delete) {
    ApiKey key = entityManager.findById(ApiKey.class, id);
    if (key != null && Objects.equals(key.getBloggerId(), bloggerId)) {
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
    if (apiKey != null && !apiKey.isBlank()) {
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
