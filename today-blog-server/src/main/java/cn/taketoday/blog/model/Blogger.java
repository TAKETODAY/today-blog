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

package cn.taketoday.blog.model;

import com.fasterxml.jackson.annotation.JsonIgnore;

import org.jspecify.annotations.Nullable;

import java.io.Serial;
import java.io.Serializable;
import java.util.Objects;

import cn.taketoday.blog.UnauthorizedException;
import infra.core.AttributeAccessor;
import infra.core.style.ToStringBuilder;
import infra.persistence.annotation.Column;
import infra.persistence.annotation.GeneratedId;
import infra.persistence.annotation.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 2019-04-07 22:00
 */
@Setter
@Getter
@Table("blogger")
@NoArgsConstructor
public class Blogger implements Serializable {
  public static final String AttributeKey = "bloggerInfo";

  public static final String AccountIdAttribute = "bloggerAccountId";

  @Serial
  private static final long serialVersionUID = 1L;

  @GeneratedId
  private Integer id;

  private Integer age;

  private String sex;
  private String name;
  private String email;

  @JsonIgnore
  private String passwd;

  @JsonIgnore
  @Column("passkey_user_handle")
  private byte @Nullable [] passkeyUserHandle;

  private String introduce;
  private String image;
  private String address;

  public Blogger(Integer id) {
    this.id = id;
  }

  @Override
  public String toString() {
    return ToStringBuilder.forInstance(this)
            .append("id", id)
            .append("age", age)
            .append("sex", sex)
            .append("name", name)
            .append("email", email)
            .append("introduce", introduce)
            .append("image", image)
            .append("address", address)
            .toString();
  }

  @Override
  public boolean equals(Object obj) {
    if (obj == this) {
      return true;
    }
    if (obj instanceof final Blogger other) {
      return Objects.equals(age, other.age)
              && Objects.equals(sex, other.sex)
              && Objects.equals(name, other.name)
              && Objects.equals(email, other.email)
              && Objects.equals(image, other.image)
              && Objects.equals(address, other.address)
              && Objects.equals(introduce, other.introduce);
    }
    return false;
  }

  @Override
  public int hashCode() {
    return Objects.hash(id, age, sex, name, email, passwd, introduce, image, address);
  }

  /**
   * Bind this instance to AttributeAccessor
   *
   * @param accessor session or request
   */
  public void bindTo(AttributeAccessor accessor) {
    accessor.setAttribute(AttributeKey, this);
  }

  // Static

  @Nullable
  public static Blogger find(AttributeAccessor accessor) {
    Object attribute = accessor.getAttribute(AttributeKey);
    if (attribute instanceof Blogger blogger) {
      return blogger;
    }
    return null;
  }

  public static Blogger obtain(AttributeAccessor accessor) {
    Blogger blogger = find(accessor);
    if (blogger == null) {
      throw new UnauthorizedException();
    }
    return blogger;
  }

  public static void unbind(AttributeAccessor accessor) {
    accessor.removeAttribute(AttributeKey);
  }

  /**
   * Is blogger logged in
   */
  public static boolean isPresent(@Nullable AttributeAccessor accessor) {
    return accessor != null && find(accessor) != null;
  }

}
