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
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/15
 */
public enum SiteLanguage implements SettingEnumType.Choice {

  SIMPLIFIED_CHINESE("zh-CN", Locale.SIMPLIFIED_CHINESE, "简体中文", "以简体中文显示界面。", "Display the interface in Simplified Chinese."),

  ENGLISH("en-US", Locale.ENGLISH, "English", "以英语显示界面。", "Display the interface in English.");

  private final String value;

  private final Locale locale;

  private final SettingEnumType.Option chinese;

  private final SettingEnumType.Option english;

  SiteLanguage(String value, Locale locale, String label, String description, String englishDescription) {
    this.value = value;
    this.locale = locale;
    this.chinese = new SettingEnumType.Option(value, label, description);
    this.english = new SettingEnumType.Option(value, label, englishDescription);
  }

  @Override
  public String value() {
    return value;
  }

  @Override
  public SettingEnumType.Option option(Locale locale) {
    return "en".equals(locale.getLanguage()) ? english : chinese;
  }

  public static @Nullable Locale resolve(@Nullable String value) {
    for (SiteLanguage language : values()) {
      if (language.value.equalsIgnoreCase(value) || language.locale.getLanguage().equalsIgnoreCase(value)) {
        return language.locale;
      }
    }
    return null;
  }
}
