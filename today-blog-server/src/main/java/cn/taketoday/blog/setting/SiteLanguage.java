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

package cn.taketoday.blog.setting;

import org.jspecify.annotations.Nullable;

import java.util.Locale;

/**
 * 站点界面和响应支持的语言。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/15
 */
public enum SiteLanguage implements SettingEnumerable<String> {

  SIMPLIFIED_CHINESE("zh-CN", Locale.SIMPLIFIED_CHINESE, "site.language.simplified-chinese"),

  ENGLISH("en-US", Locale.ENGLISH, "site.language.english");

  private final String value;

  private final Locale locale;

  private final String messageId;

  SiteLanguage(String value, Locale locale, String messageId) {
    this.value = value;
    this.locale = locale;
    this.messageId = messageId;
  }

  @Override
  public String getValue() {
    return value;
  }

  @Override
  public String getMessageId() {
    return messageId;
  }

  public static @Nullable Locale resolve(@Nullable String value) {
    for (SiteLanguage language : values()) {
      if (language.value.equalsIgnoreCase(value)
              || language.locale.getLanguage().equalsIgnoreCase(value)) {
        return language.locale;
      }
    }
    return null;
  }
}
