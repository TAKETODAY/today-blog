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

package cn.taketoday.blog.web.console;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.annotation.JsonProperty;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import cn.taketoday.blog.config.SettingMessageSourceConfiguration;
import cn.taketoday.blog.log.Logging;
import cn.taketoday.blog.problem.CommonProblems;
import cn.taketoday.blog.problem.ProblemException;
import cn.taketoday.blog.setting.ConsoleSettingAccess;
import cn.taketoday.blog.setting.SettingDefinition;
import cn.taketoday.blog.setting.SettingEntry;
import cn.taketoday.blog.setting.SettingEnumType;
import cn.taketoday.blog.setting.SettingEnumerable;
import cn.taketoday.blog.setting.SettingGroup;
import cn.taketoday.blog.setting.SettingService;
import cn.taketoday.blog.setting.SettingValueType;
import cn.taketoday.blog.web.interceptor.RequiresBlogger;
import infra.beans.factory.annotation.Qualifier;
import infra.context.MessageSource;
import infra.http.HttpStatus;
import infra.http.MediaType;
import infra.util.StringUtils;
import infra.web.annotation.GET;
import infra.web.annotation.PUT;
import infra.web.annotation.RequestBody;
import infra.web.annotation.RequestMapping;
import infra.web.annotation.ResponseStatus;
import infra.web.annotation.RestController;

/**
 * 博客系统设置控制台处理器。
 * <p>
 * 提供系统设置查询、更新和恢复默认值，仅限博主访问。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 3.2 2025/1/11 22:09
 */
@RequiresBlogger
@RestController
@RequestMapping("/api/console/settings")
class SettingConsoleHttpHandler {

  private final SettingService settingService;

  private final MessageSource messages;

  public SettingConsoleHttpHandler(SettingService settingService,
          @Qualifier(SettingMessageSourceConfiguration.BEAN_NAME) MessageSource messages) {
    this.settingService = settingService;
    this.messages = messages;
  }

  @GET
  public List<SettingView> items(@Nullable String name, @Nullable String group, Locale locale) {
    var entries = StringUtils.hasText(group) ? settingService.listSettingsByGroup(group) : settingService.searchSettings(name);
    return entries.stream().map(entry -> SettingView.from(entry, locale, messages)).toList();
  }

  @GET("/groups")
  public List<SettingGroup> groups() {
    return settingService.settingGroups();
  }

  @PUT
  @Logging(title = "更新系统设置", content = "更新: #{#setting.name}")
  public void update(@RequestBody SettingUpdate setting) {
    String name = setting.name();
    String value = setting.value();
    if (name == null || value == null) {
      throw new ProblemException(CommonProblems.INVALID_REQUEST);
    }
    ConsoleSettingAccess.requireGeneralSetting(name);
    settingService.update(name, value);
  }

  @PUT(path = "/batch", consumes = MediaType.APPLICATION_JSON_VALUE)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Logging(title = "批量更新系统设置", content = "更新: #{#changes.keySet()}")
  public void updateBatch(@RequestBody Map<String, @Nullable String> changes) {
    if (changes.isEmpty()) {
      throw new ProblemException(CommonProblems.INVALID_REQUEST);
    }
    changes.keySet().forEach(ConsoleSettingAccess::requireGeneralSetting);
    settingService.update(changes);
  }

  @PUT("/default")
  @Logging(title = "恢复系统设置默认值", content = "恢复: #{#setting.name}")
  public void restoreDefault(@RequestBody SettingRestore setting) {
    String name = setting.name();
    if (name == null) {
      throw new ProblemException(CommonProblems.INVALID_REQUEST);
    }
    ConsoleSettingAccess.requireGeneralSetting(name);
    settingService.restoreDefault(name, setting.currentValue(), setting.defaultValue());
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  record SettingUpdate(@Nullable String name, @Nullable String value) {
  }

  record SettingRestore(@Nullable String name,
          @JsonProperty(required = true) @Nullable String currentValue,
          @JsonProperty(required = true) @Nullable String defaultValue) {
  }

  /**
   * 后台配置项的有效值和显示定义。
   */
  record SettingView(String name, @JsonInclude(Include.NON_NULL) @Nullable String value, boolean open,
          boolean secret, @JsonInclude(Include.NON_NULL) @Nullable Boolean configured,
          @JsonInclude(Include.NON_NULL) @Nullable String label,
          @Nullable String description, SettingValueType valueType,
          @JsonInclude(Include.NON_EMPTY) List<String> allowedValues,
          @JsonInclude(Include.NON_NULL) @Nullable String enumType,
          @JsonInclude(Include.NON_EMPTY) List<SettingOption> enumOptions,
          boolean hasDefault, @JsonInclude(Include.NON_NULL) @Nullable String defaultValue) {

    static SettingView from(SettingEntry entry, Locale locale, MessageSource messages) {
      SettingDefinition definition = entry.definition();
      if (definition == null) {
        return new SettingView(entry.name(), entry.value(), false, false, null, null, null, SettingValueType.string,
                List.of(), null, List.of(), false, null);
      }
      boolean secret = definition.secret();
      String enumType = definition.enumType();
      List<SettingOption> options = enumType == null ? List.of()
              : SettingEnumType.choices(enumType).stream().map(choice -> settingOption(choice, locale, messages)).toList();
      return new SettingView(entry.name(), entry.value(), definition.isPublic() && !secret, secret,
              secret ? entry.configured() : null, definition.name(), definition.description(), definition.valueType(),
              definition.allowedValues(), enumType, options, !secret, secret ? null : definition.defaultValue());
    }

    private static SettingOption settingOption(SettingEnumerable<String> choice, Locale locale, MessageSource messages) {
      String messageId = choice.getMessageId();
      return new SettingOption(choice.name(), choice.getValue(), messages.getMessage(messageId, null, locale),
              messages.getMessage(messageId + ".description", null, locale));
    }
  }

}
