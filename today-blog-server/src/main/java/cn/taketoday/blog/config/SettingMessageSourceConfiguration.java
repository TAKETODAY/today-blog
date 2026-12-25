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

package cn.taketoday.blog.config;

import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;

import infra.aot.hint.RuntimeHints;
import infra.aot.hint.RuntimeHintsRegistrar;
import infra.context.MessageSource;
import infra.context.annotation.Configuration;
import infra.context.annotation.ImportRuntimeHints;
import infra.context.support.ResourceBundleMessageSource;
import infra.stereotype.Component;

/**
 * 配置设置选项文案的消息源。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/21
 */
@Configuration(proxyBeanMethods = false)
@ImportRuntimeHints(SettingMessageSourceConfiguration.Hints.class)
public class SettingMessageSourceConfiguration {

  /**
   * 设置选项消息源的 Bean 名称。
   */
  public static final String BEAN_NAME = "settingMessageSource";

  private static final String BASENAME = "i18n.settings.options";

  @Component(value = BEAN_NAME, defaultCandidate = false)
  static MessageSource settingMessageSource() {
    var messages = new ResourceBundleMessageSource();
    messages.setBasename(BASENAME);
    messages.setDefaultCharset(StandardCharsets.UTF_8);
    messages.setFallbackToSystemLocale(false);
    return messages;
  }

  static class Hints implements RuntimeHintsRegistrar {

    @Override
    public void registerHints(RuntimeHints hints, @Nullable ClassLoader classLoader) {
      hints.resources().registerResourceBundle(BASENAME);
    }
  }
}
