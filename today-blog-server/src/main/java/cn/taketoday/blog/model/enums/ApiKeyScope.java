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

package cn.taketoday.blog.model.enums;

import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * API Key 可被授予的操作范围。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/13
 */
public enum ApiKeyScope {

  ARTICLE_READ("article:read"),

  ARTICLE_WRITE("article:write"),

  ATTACHMENT_UPLOAD("attachment:upload"),

  ARTICLE_DRAFT("article:draft"),

  ATTACHMENT_READ("attachment:read"),

  STATISTICS_READ("statistics:read"),

  COMMENT_READ("comment:read"),

  COMMENT_MODERATE("comment:moderate");

  private final String value;

  ApiKeyScope(String value) {
    this.value = value;
  }

  public String value() {
    return value;
  }

  public static Set<ApiKeyScope> parse(Collection<String> values) {
    Set<ApiKeyScope> scopes = EnumSet.noneOf(ApiKeyScope.class);
    for (String value : values) {
      ApiKeyScope scope = Arrays.stream(values()).filter(candidate -> candidate.value.equals(value))
              .findFirst().orElseThrow(() -> new IllegalArgumentException("Unknown API Key scope"));
      scopes.add(scope);
    }
    return scopes;
  }

  public static String encode(Set<ApiKeyScope> scopes) {
    return scopes.stream().sorted().map(ApiKeyScope::value).collect(Collectors.joining(","));
  }
}
