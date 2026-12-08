/*
 * Copyright 2017 - 2025 the original author or authors.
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

import java.util.Objects;

import cn.taketoday.blog.model.Blogger;
import infra.jdbc.Query;
import infra.jdbc.RepositoryManager;
import infra.persistence.EntityManager;
import infra.stereotype.Service;
import lombok.RequiredArgsConstructor;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 2019-04-07 21:57
 */
@Service
@RequiredArgsConstructor
public class BloggerService {

  private volatile @Nullable Blogger blogger;

  private final EntityManager entityManager;

  private final RepositoryManager repository;

  public @Nullable Blogger fetchBlogger() {
    try (Query query = repository.createQuery("SELECT * FROM blogger ORDER BY id LIMIT 1")) {
      Blogger blogger = query.iterate(Blogger.class).unique();
      setBlogger(blogger);
      return blogger;
    }
  }

  /** Read the current single blogger account without relying on cached profile or account state. */
  public @Nullable Blogger activeAccount() {
    Blogger account = fetchBlogger();
    return account != null && Boolean.TRUE.equals(account.getAuthEnabled()) ? account : null;
  }

  public @Nullable Blogger activeAccount(int id) {
    Blogger account = activeAccount();
    return account != null && Objects.equals(account.getId(), id) ? account : null;
  }

  public void updateAccount(Blogger account) {
    entityManager.updateById(account);
    setBlogger(null);
  }

  public void setBlogger(@Nullable Blogger blogger) {
    this.blogger = blogger;
  }

  public @Nullable Blogger getBlogger() {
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
