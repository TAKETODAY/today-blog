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

package cn.taketoday.blog.setting;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import cn.taketoday.blog.problem.ProblemException;
import infra.aot.hint.MemberCategory;
import infra.aot.hint.RuntimeHints;
import infra.aot.hint.RuntimeHintsRegistrar;
import infra.core.io.PathMatchingPatternResourceLoader;
import infra.core.io.PatternResourceLoader;
import infra.core.io.Resource;
import infra.util.Assert;
import infra.util.StringUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.cfg.JsonNodeFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * 从各模块的类路径收集配置定义，保留分组首次出现及组内条目声明的顺序。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/09
 */
final class SettingDefinitions {

  private static final String DEFINITIONS = "classpath*:META-INF/today-blog/settings.json";

  private final TreeMap<String, SettingDefinition> declaredDefinitions = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

  private final List<SettingDefinition> entries;

  private final List<SettingGroup> groups;

  private final Map<String, SettingGroup> groupsById;

  SettingDefinitions(PatternResourceLoader resourceLoader) {
    try {
      var resources = resourceLoader.getResources(DEFINITIONS);
      var reader = JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
              .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
              .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
              .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
              .disable(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES)
              .withCoercionConfig(String.class, config -> config
                      .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                      .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                      .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
              .build().readerFor(SettingsDocument.class);

      var entries = new ArrayList<SettingDefinition>();
      Map<String, SettingGroup> groups = new LinkedHashMap<>();

      for (Resource resource : resources) {
        try (InputStream input = resource.getInputStream()) {
          mergeDefinitions(reader.readValue(input), resource, entries, groups);
        }
        catch (JacksonException ex) {
          throw new IllegalArgumentException("Cannot parse setting definitions in " + resource, ex);
        }
      }
      if (declaredDefinitions.isEmpty()) {
        throw new IllegalStateException("No setting definitions found: " + DEFINITIONS);
      }

      this.entries = List.copyOf(entries);
      this.groups = List.copyOf(groups.values());
      this.groupsById = Map.copyOf(groups);
    }
    catch (IOException ex) {
      throw new UncheckedIOException("Cannot load " + DEFINITIONS, ex);
    }
  }

  public List<SettingGroup> groups() {
    return groups;
  }

  /**
   * 按声明顺序返回指定分组的设置定义。
   *
   * @param group 分组键，区分大小写
   * @return 不可修改的定义列表；分组不存在时返回空列表
   */
  public List<SettingDefinition> entries(String group) {
    SettingGroup definition = groupsById.get(group);
    return definition == null ? List.of() : definition.entries();
  }

  public List<SettingDefinition> entries() {
    return entries;
  }

  public @Nullable SettingDefinition find(String id) {
    SettingDefinition definition = findDeclared(id);
    return definition != null && id.equals(definition.id()) ? definition : null;
  }

  public @Nullable SettingDefinition findSecret(String id) {
    SettingDefinition definition = findDeclared(id);
    return definition != null && definition.secret() ? definition : null;
  }

  public @Nullable SettingDefinition findDeclared(String id) {
    return declaredDefinitions.get(id);
  }

  static String settingGroup(String name) {
    int separator = name.indexOf('.');
    // 点号表示没有命名空间的历史配置。
    return separator > 0 ? name.substring(0, separator) : ".";
  }

  private void mergeDefinitions(@Nullable SettingsDocument document, Resource resource,
          List<SettingDefinition> entries, Map<String, SettingGroup> groups) {
    if (document == null) {
      throw new IllegalArgumentException("Expected a settings object in " + resource);
    }
    for (var entry : document.groups.entrySet()) {
      String group = entry.getKey();
      GroupDocument definition = entry.getValue();
      SettingGroup previous = groups.get(group);
      var groupEntries = new ArrayList<SettingDefinition>();
      if (previous != null) {
        groupEntries.addAll(previous.entries());
      }
      for (EntryDocument setting : definition.entries()) {
        SettingDefinition merged = mergeDefinition(group, setting, resource);
        entries.add(merged);
        groupEntries.add(merged);
      }
      String name = previous == null ? definition.name() : previous.name();
      String description = previous == null ? definition.description() : previous.description();
      groups.put(group, new SettingGroup(group, name, description, groupEntries));
    }
  }

  private SettingDefinition mergeDefinition(String group, @Nullable EntryDocument entry, Resource resource) {
    if (entry == null) {
      throw new IllegalArgumentException("Invalid setting in group " + group + " in " + resource);
    }
    String id = entry.id;
    if (StringUtils.isBlank(id)) {
      throw new IllegalArgumentException("Missing or blank setting id in group " + group + " in " + resource);
    }
    if (declaredDefinitions.containsKey(id)) {
      throw new IllegalArgumentException("Duplicate setting definition: " + id + " in " + resource);
    }
    if (!group.equals(settingGroup(id))) {
      throw new IllegalArgumentException("Setting id " + id + " does not match group " + group + " in " + resource);
    }
    JsonNode rawDefault = entry.defaultValue;
    if (rawDefault == null) {
      throw new IllegalArgumentException("Missing defaultValue: " + id + " in " + resource);
    }
    if (entry.secret && (entry.isPublic || !rawDefault.isNull())) {
      throw new IllegalArgumentException("Secret setting cannot be public or have a non-null default: " + id + " in " + resource);
    }
    if (entry.valueType == null) {
      throw new IllegalArgumentException("Invalid valueType: " + id + " in " + resource);
    }
    String name = entry.name;
    if (StringUtils.isBlank(name)) {
      throw new IllegalArgumentException("Invalid display name: " + id + " in " + resource);
    }
    try {
      SettingValueType type = SettingValueType.fromDefinition(entry.valueType);
      SettingValueRules rules = SettingValueRules.forDefinition(entry.rules, entry.enumType, type);
      boolean nullableString = type == SettingValueType.string && !entry.secret && rules.allowedValues().isEmpty();
      if (Boolean.TRUE.equals(entry.allowNull) && !nullableString) {
        throw new IllegalArgumentException("allowNull requires a non-secret string setting without allowedValues");
      }
      if (!entry.secret && type == SettingValueType.enumeration && !rawDefault.isString()) {
        throw new IllegalArgumentException("Enum settings require a string defaultValue");
      }
      if (!entry.secret && type == SettingValueType.list && !rawDefault.isArray()) {
        throw new IllegalArgumentException("List settings require an array defaultValue");
      }
      if (!entry.secret && type == SettingValueType.map && !rawDefault.isObject()) {
        throw new IllegalArgumentException("Map settings require an object defaultValue");
      }
      String defaultValue = settingValue(rawDefault, type);
      boolean allowNull = nullableString && !Boolean.FALSE.equals(entry.allowNull);
      if (!entry.secret) {
        rules.validate(id, type, defaultValue, allowNull);
      }
      var definition = new SettingDefinition(id, defaultValue, entry.isPublic, entry.secret, allowNull, name,
              scalar(entry.description), type, rules, entry.enumType);
      declaredDefinitions.put(id, definition);
      return definition;
    }
    catch (IllegalArgumentException | ProblemException ex) {
      throw new IllegalArgumentException("Invalid definition for " + id + " in " + resource, ex);
    }
  }

  private static @Nullable String settingValue(JsonNode value, SettingValueType type) {
    if (value == null || value.isNull()) {
      return null;
    }
    if (type == SettingValueType.list || type == SettingValueType.map) {
      return value.toString();
    }
    return scalar(value);
  }

  private static @Nullable String scalar(@Nullable JsonNode value) {
    if (value == null || value.isNull()) {
      return null;
    }
    if (value.isNumber()) {
      return value.numberValue().toString();
    }
    if (value.isString() || value.isBoolean()) {
      return value.asString();
    }
    throw new IllegalArgumentException("Option values must be scalars");
  }

  public static SettingDefinitions forDefaults() {
    return new SettingDefinitions(new PathMatchingPatternResourceLoader());
  }

  @JsonIgnoreProperties("$schema")
  private static final class SettingsDocument {

    private final Map<String, GroupDocument> groups = new LinkedHashMap<>();

    @JsonAnySetter
    private void addGroup(String name, @Nullable GroupDocument group) {
      if (group == null) {
        throw new IllegalArgumentException("Setting group must be an object: " + name);
      }
      groups.put(name, group);
    }
  }

  record GroupDocument(String name, String description, List<EntryDocument> entries) {
    GroupDocument {
      Assert.notEmpty(entries, "Group entries must contain at least one setting definition");
    }
  }

  private static final class EntryDocument {

    @JsonSetter(nulls = Nulls.FAIL)
    public @Nullable String id;

    @JsonSetter(nulls = Nulls.FAIL)
    public @Nullable String name;

    public @Nullable String valueType;

    // 字段缺失时为 Java null，显式的 JSON null 则绑定为 NullNode。
    public @Nullable JsonNode defaultValue;

    public @Nullable JsonNode description;

    @JsonSetter(value = "public", nulls = Nulls.FAIL)
    public boolean isPublic;

    @JsonSetter(nulls = Nulls.FAIL)
    public boolean secret;

    @JsonSetter(nulls = Nulls.FAIL)
    public @Nullable Boolean allowNull;

    @JsonSetter(nulls = Nulls.FAIL)
    public @Nullable String enumType;

    @JsonSetter(nulls = Nulls.FAIL)
    public SettingValueRules.@Nullable Document rules;
  }

  static class Hints implements RuntimeHintsRegistrar {

    @Override
    public void registerHints(RuntimeHints hints, @Nullable ClassLoader classLoader) {
      hints.resources().registerPattern(DEFINITIONS);
      hints.reflection().registerType(SettingsDocument.class, MemberCategory.INVOKE_DECLARED_CONSTRUCTORS, MemberCategory.INVOKE_DECLARED_METHODS);
      for (Class<?> type : List.of(GroupDocument.class, EntryDocument.class, SettingValueRules.Document.class)) {
        hints.reflection().registerType(type, MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
                MemberCategory.ACCESS_DECLARED_FIELDS, MemberCategory.INVOKE_DECLARED_METHODS);
      }
    }
  }
}
