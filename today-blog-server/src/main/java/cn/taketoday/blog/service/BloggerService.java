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

import java.security.SecureRandom;

import cn.taketoday.blog.model.Blogger;
import infra.persistence.EntityManager;
import infra.stereotype.Service;
import infra.transaction.annotation.Transactional;
import infra.util.Assert;
import lombok.RequiredArgsConstructor;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 2019-04-07 21:57
 */
@Service
@Deprecated
@RequiredArgsConstructor
public class BloggerService {

  private static final SecureRandom random = new SecureRandom();

  private final EntityManager entityManager;

  private volatile @Nullable Blogger blogger;

  public Blogger fetchBlogger() {
    Blogger blogger = findCurrentAccount();
    setBlogger(blogger);
    Assert.state(blogger != null, "Blogger not set");
    return blogger;
  }

  /**
   * 直接查询当前站点账号，以确认账号仍然存在。
   */
  public @Nullable Blogger findCurrentAccount() {
    try (var iterator = entityManager.iterate(Blogger.class)) {
      return iterator.unique();
    }
  }

  @Transactional
  public byte[] getOrCreatePasskeyAccountId() {
    // 首次注册时锁住博主行，避免并发生成不同的 Passkey 账号标识。
    Blogger blogger = getBlogger();
    byte[] accountId = blogger.getPasskeyAccountId();
    if (accountId == null) {
      accountId = new byte[32];
      random.nextBytes(accountId);
      blogger.setPasskeyAccountId(accountId);
      entityManager.updateById(blogger, (entity, property) -> property.getName().equals("passkeyAccountId"));
    }
    return accountId;
  }

  public void updateAccount(Blogger account) {
    entityManager.updateById(account);
    setBlogger(null);
  }

  public void setBlogger(@Nullable Blogger blogger) {
    this.blogger = blogger;
  }

  public Blogger getBlogger() {
    Blogger blogger = this.blogger;
    if (blogger == null) {
      synchronized(this) {
        blogger = this.blogger;
        if (blogger == null) {
          blogger = fetchBlogger();
          setBlogger(blogger);
        }
      }
    }
    return blogger;
  }

}
