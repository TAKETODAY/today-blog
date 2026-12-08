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

import java.security.SecureRandom;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import cn.taketoday.blog.model.Blogger;
import infra.persistence.EntityManager;
import infra.persistence.EntityMetadata;
import infra.persistence.annotation.Column;
import infra.persistence.annotation.EntityRef;
import infra.persistence.annotation.GeneratedId;
import infra.persistence.annotation.Id;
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

  private static final SecureRandom random = new SecureRandom();

  private final EntityManager entities;

  public PasskeyRepository(EntityManager entities) {
    this.entities = entities;
  }

  @Transactional
  public byte[] getOrCreateHandle(int bloggerId) {
    // Serialize first enrollment even when the handle row does not exist yet.
    if (entities.findUnique(Blogger.class, new LockedRow("id", bloggerId)) == null) {
      throw new IllegalStateException("Cannot create a Passkey handle without a blogger account");
    }
    AccountRow account = entities.findUnique(AccountRow.class, new LockedRow("blogger_id", bloggerId));
    if (account == null) {
      account = new AccountRow();
      account.bloggerId = bloggerId;
      account.userHandle = new byte[32];
      random.nextBytes(account.userHandle);
      entities.persist(account);
    }
    return account.userHandle;
  }

  boolean hasActiveCredentials(int bloggerId) {
    return entities.count(CredentialRow.class, new ActiveCredentials(bloggerId)).longValue() != 0;
  }

  List<byte[]> activeCredentialIds(int bloggerId) {
    return entities.find(CredentialRow.class, new ActiveCredentials(bloggerId)).stream()
            .map(row -> row.credentialId)
            .toList();
  }

  Optional<Integer> findBloggerId(byte[] userHandle) {
    return Optional.ofNullable(entities.findUnique(AccountRow.class, Map.of("userHandle", userHandle)))
            .map(account -> account.bloggerId);
  }

  Optional<Credential> lookup(int bloggerId, byte[] credentialId) {
    return Optional.ofNullable(entities.findUnique(CredentialRow.class,
                    Map.of("credentialId", credentialId, "bloggerId", bloggerId)))
            .filter(row -> row.revokedAt == null)
            .map(row -> new Credential(row.credentialId, row.publicKeyCose,
                    row.signatureCount, row.backupEligible, row.backedUp));
  }

  boolean exists(byte[] credentialId) {
    return entities.count(CredentialRow.class, Map.of("credentialId", credentialId)).longValue() != 0;
  }

  void insert(int bloggerId, String name, Credential credential) {
    CredentialRow row = new CredentialRow();
    row.bloggerId = bloggerId;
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
  public boolean recordUse(int bloggerId, byte[] credentialId, long count, boolean backedUp) {
    // Lock the current credential before rechecking revocation and its counter.
    CredentialRow row = entities.findUnique(CredentialRow.class, new LockedRow("credential_id", credentialId));
    if (row == null || row.bloggerId != bloggerId || row.revokedAt != null) {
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

  List<Summary> list(int bloggerId) {
    return entities.find(SummaryRow.class, new BloggerCredentials(bloggerId)).stream()
            .map(row -> new Summary(row.id, row.name, row.createdAt, row.lastUsedAt, row.revokedAt))
            .toList();
  }

  @Transactional
  public boolean revoke(int bloggerId, long id) {
    CredentialRow row = lockOwnedCredential(bloggerId, id);
    if (row == null || row.revokedAt != null) {
      return false;
    }
    row.revokedAt = Instant.now();
    return entities.updateById(row, (entity, property) -> property.getName().equals("revokedAt")) == 1;
  }

  @Transactional
  public boolean deleteRevoked(int bloggerId, long id) {
    CredentialRow row = lockOwnedCredential(bloggerId, id);
    return row != null && row.revokedAt != null && entities.delete(CredentialRow.class, id) == 1;
  }

  private @Nullable CredentialRow lockOwnedCredential(int bloggerId, long id) {
    CredentialRow row = entities.findUnique(CredentialRow.class, new LockedRow("id", id));
    return row != null && row.bloggerId == bloggerId ? row : null;
  }

  @Table("t_passkey_account")
  static class AccountRow {

    @Id
    @Column("blogger_id")
    public Integer bloggerId;

    @Column("user_handle")
    public byte[] userHandle;
  }

  @Table("t_passkey")
  static class CredentialRow {

    @GeneratedId
    public Long id;

    @Column("blogger_id")
    public int bloggerId;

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

    public final int bloggerId;

    @WhereIsNull
    public final @Nullable Instant revokedAt = null;

    ActiveCredentials(int bloggerId) {
      this.bloggerId = bloggerId;
    }
  }

  @EntityRef(CredentialRow.class)
  static class SummaryRow {

    public long id;

    public String name;

    public Instant createdAt;

    public @Nullable Instant lastUsedAt;

    public @Nullable Instant revokedAt;
  }

  @EntityRef(CredentialRow.class)
  @OrderByClause("id DESC")
  static class BloggerCredentials {

    public final int bloggerId;

    BloggerCredentials(int bloggerId) {
      this.bloggerId = bloggerId;
    }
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
