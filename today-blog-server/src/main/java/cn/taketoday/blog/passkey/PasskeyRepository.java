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
 * along with this program.  If not, see [https://www.gnu.org/licenses/]
 */

package cn.taketoday.blog.passkey;

import org.jspecify.annotations.Nullable;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import infra.persistence.EntityManager;
import infra.persistence.EntityMetadata;
import infra.persistence.annotation.Column;
import infra.persistence.annotation.EntityRef;
import infra.persistence.annotation.GeneratedId;
import infra.persistence.annotation.OrderByClause;
import infra.persistence.annotation.Table;
import infra.persistence.annotation.WhereIsNull;
import infra.persistence.query.SimpleSelectQueryStatement;
import infra.persistence.query.StatementSequence;
import infra.persistence.sql.SimpleSelect;
import infra.stereotype.Repository;
import infra.transaction.annotation.Transactional;

/**
 * WebAuthn 公钥凭据及其账号归属。管理接口只返回凭据元数据。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/08
 */
@Repository
public class PasskeyRepository {

  private final EntityManager entities;

  public PasskeyRepository(EntityManager entities) {
    this.entities = entities;
  }

  boolean hasActiveCredentials() {
    return entities.count(CredentialRow.class, new ActiveCredentials()).longValue() != 0;
  }

  List<byte[]> activeCredentialIds() {
    return entities.find(CredentialRow.class, new ActiveCredentials()).stream()
            .map(row -> row.credentialId)
            .toList();
  }

  Optional<Credential> lookup(byte[] credentialId) {
    return Optional.ofNullable(entities.findUnique(CredentialRow.class, Map.of("credentialId", credentialId)))
            .filter(row -> row.revokedAt == null)
            .map(row -> new Credential(row.credentialId, row.publicKeyCose,
                    row.signatureCount, row.backupEligible, row.backedUp));
  }

  boolean exists(byte[] credentialId) {
    return entities.count(CredentialRow.class, Map.of("credentialId", credentialId)).longValue() != 0;
  }

  void insert(String name, Credential credential) {
    CredentialRow row = new CredentialRow();
    row.name = name;
    row.credentialId = credential.id();
    row.publicKeyCose = credential.publicKeyCose();
    row.signatureCount = credential.signatureCount();
    row.backupEligible = credential.backupEligible();
    row.backedUp = credential.backedUp();
    row.createdAt = Instant.now();
    entities.persist(row);
  }

  @Transactional
  public boolean recordUse(byte[] credentialId, long count, boolean backedUp) {
    // Lock the current credential before rechecking revocation and its counter.
    CredentialRow row = entities.findUnique(CredentialRow.class, new LockedRow("credential_id", credentialId));
    if (row == null || row.revokedAt != null) {
      return false;
    }
    if (!row.backupEligible && count <= row.signatureCount && (count != 0 || row.signatureCount != 0)) {
      return false;
    }
    row.signatureCount = Math.max(row.signatureCount, count);
    row.backedUp = backedUp;
    row.lastUsedAt = Instant.now();
    return entities.updateById(row, (entity, property) -> switch (property.getName()) {
      case "signatureCount", "backedUp", "lastUsedAt" -> true;
      default -> false;
    }) == 1;
  }

  List<Summary> list() {
    return entities.find(SummaryRow.class).stream()
            .map(row -> new Summary(row.id, row.name, row.createdAt, row.lastUsedAt, row.revokedAt))
            .toList();
  }

  @Transactional
  public boolean revoke(long id) {
    CredentialRow row = entities.findUnique(CredentialRow.class, new LockedRow("id", id));
    if (row == null || row.revokedAt != null) {
      return false;
    }
    row.revokedAt = Instant.now();
    return entities.updateById(row, (entity, property) -> property.getName().equals("revokedAt")) == 1;
  }

  @Transactional
  public boolean deleteRevoked(long id) {
    CredentialRow row = entities.findUnique(CredentialRow.class, new LockedRow("id", id));
    return row != null && row.revokedAt != null && entities.delete(CredentialRow.class, id) == 1;
  }

  @Table("t_passkey")
  static class CredentialRow {

    @GeneratedId
    public Long id;

    @Column("credential_id")
    public byte[] credentialId;

    @Column("public_key_cose")
    public byte[] publicKeyCose;

    public String name;

    @Column("signature_count")
    public long signatureCount;

    @Column("backup_eligible")
    public boolean backupEligible;

    @Column("backed_up")
    public boolean backedUp;

    @Column("created_at")
    public Instant createdAt;

    @Column("last_used_at")
    public @Nullable Instant lastUsedAt;

    @Column("revoked_at")
    public @Nullable Instant revokedAt;
  }

  @EntityRef(CredentialRow.class)
  static class ActiveCredentials {

    @WhereIsNull
    public final @Nullable Instant revokedAt = null;
  }

  @EntityRef(CredentialRow.class)
  @OrderByClause("id DESC")
  static class SummaryRow {

    public long id;

    public String name;

    public Instant createdAt;

    public @Nullable Instant lastUsedAt;

    public @Nullable Instant revokedAt;
  }

  private static class LockedRow extends SimpleSelectQueryStatement {

    private final String column;

    private final Object key;

    LockedRow(String column, Object key) {
      this.column = column;
      this.key = key;
    }

    @Override
    public StatementSequence render(EntityMetadata metadata) {
      StatementSequence select = super.render(metadata);
      return platform -> select.toStatementString(platform) + platform.getForUpdateString();
    }

    @Override
    protected void renderInternal(EntityMetadata metadata, SimpleSelect select) {
      select.addRestriction(column);
    }

    @Override
    public int setParameter(EntityMetadata metadata, PreparedStatement statement, int parameterIndex) throws SQLException {
      statement.setObject(parameterIndex, key);
      return parameterIndex + 1;
    }
  }

  record Credential(byte[] id, byte[] publicKeyCose, long signatureCount, boolean backupEligible, boolean backedUp) {
  }

  public record Summary(long id, String name, Instant createdAt,
          @Nullable Instant lastUsedAt, @Nullable Instant revokedAt) {
  }

}
