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

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URL;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import cn.taketoday.blog.problem.ProblemException;
import infra.aot.hint.RuntimeHints;
import infra.aot.hint.RuntimeHintsRegistrar;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * 从各模块的类路径收集配置定义。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/09
 */
final class SettingDefinitions {

  private static final String DEFINITIONS = "META-INF/today-blog/settings.json";

  private final Map<String, String> groupNames = new TreeMap<>();

  private final Map<String, String> groupDescriptions = new TreeMap<>();

  private final Map<String, SettingDefinition> definitions = new TreeMap<>();

  private final Map<String, SettingDefinition> declaredDefinitions = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

  SettingDefinitions() {
    try {
      var resources = SettingDefinitions.class.getClassLoader().getResources(DEFINITIONS);
      var mapper = JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
              .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
      while (resources.hasMoreElements()) {
        URL resource = resources.nextElement();
        try (InputStream input = resource.openStream()) {
          readDefinitions(mapper.readValue(input, Map.class), resource);
        }
      }
      if (definitions.isEmpty()) {
        throw new IllegalStateException("No setting definitions found: " + DEFINITIONS);
      }
    }
    catch (IOException ex) {
      throw new UncheckedIOException("Cannot load " + DEFINITIONS, ex);
    }
  }

  Collection<SettingDefinition> entries() {
    return List.copyOf(definitions.values());
  }

  @Nullable SettingDefinition find(String name) {
    return definitions.get(name);
  }

  @Nullable SettingDefinition findSecret(String name) {
    SettingDefinition definition = findDeclared(name);
    return definition != null && definition.secret() ? definition : null;
  }

  @Nullable SettingDefinition findDeclared(String name) {
    return declaredDefinitions.get(name);
  }

  private void readDefinitions(Map<?, ?> groups, URL resource) {
    for (var groupEntry : groups.entrySet()) {
      if ("$schema".equals(groupEntry.getKey())) {
        continue;
      }
      if (!(groupEntry.getKey() instanceof String group) || !(groupEntry.getValue() instanceof Map<?, ?> fields)
              || !(fields.get("keys") instanceof List<?> entries)) {
        throw new IllegalArgumentException("Invalid setting group: " + groupEntry.getKey() + " in " + resource);
      }
      mergeGroupField(groupNames, group, "name", fields.get("name"), resource);
      mergeGroupField(groupDescriptions, group, "description", fields.get("description"), resource);
      for (Object entry : entries) {
        if (!(entry instanceof Map<?, ?> settingFields) || !(settingFields.get("name") instanceof String key)) {
          throw new IllegalArgumentException("Invalid setting in group " + group + " in " + resource);
        }
        String name = ".".equals(group) ? key : group + "." + key;
        if (key.isBlank() || !group.equals(SettingService.settingGroup(name))) {
          throw new IllegalArgumentException("Invalid setting name: " + name + " in " + resource);
        }
        if (declaredDefinitions.containsKey(name)) {
          throw new IllegalArgumentException("Duplicate setting definition: " + name + " in " + resource);
        }
        if (!settingFields.containsKey("defaultValue")) {
          throw new IllegalArgumentException("Missing defaultValue: " + name + " in " + resource);
        }
        Object publicFlag = settingFields.get("public");
        if (settingFields.containsKey("public") && !(publicFlag instanceof Boolean)) {
          throw new IllegalArgumentException("Invalid public flag: " + name + " in " + resource);
        }
        Object secretFlag = settingFields.get("secret");
        if (settingFields.containsKey("secret") && !(secretFlag instanceof Boolean)) {
          throw new IllegalArgumentException("Invalid secret flag: " + name + " in " + resource);
        }
        boolean open = Boolean.TRUE.equals(publicFlag);
        boolean secret = Boolean.TRUE.equals(secretFlag);
        if (secret && (open || settingFields.get("defaultValue") != null)) {
          throw new IllegalArgumentException("Secret setting cannot be public or have a non-null default: " + name + " in " + resource);
        }
        if (!(settingFields.get("valueType") instanceof String valueType)) {
          throw new IllegalArgumentException("Invalid valueType: " + name + " in " + resource);
        }
        Object label = settingFields.get("label");
        if (settingFields.containsKey("label") && (!(label instanceof String text) || text.isBlank())) {
          throw new IllegalArgumentException("Invalid label: " + name + " in " + resource);
        }
        try {
          SettingValueType type = SettingValueType.fromDefinition(valueType);
          SettingValueRules rules = SettingValueRules.forDefinition(settingFields, type);
          if (!secret && type == SettingValueType.enumeration && !(settingFields.get("defaultValue") instanceof String)) {
            throw new IllegalArgumentException("Enum settings require a string defaultValue");
          }
          String defaultValue = scalar(settingFields.get("defaultValue"));
          if (!secret) {
            rules.validate(name, type, defaultValue);
          }
          var definition = new SettingDefinition(name, defaultValue, open, secret, (String) label,
                  scalar(settingFields.get("description")), type, rules, (String) settingFields.get("enumType"));
          declaredDefinitions.put(name, definition);
          definitions.put(name, definition);
        }
        catch (IllegalArgumentException | ProblemException ex) {
          throw new IllegalArgumentException("Invalid definition for " + name + " in " + resource, ex);
        }
      }
    }
  }

  private static void mergeGroupField(Map<String, String> metadata, String group, String field,
          @Nullable Object value, URL resource) {
    if (value == null) {
      return;
    }
    if (!(value instanceof String text)) {
      throw new IllegalArgumentException("Invalid group " + field + ": " + group + " in " + resource);
    }
    String previous = metadata.putIfAbsent(group, text);
    if (previous != null && !previous.equals(text)) {
      throw new IllegalArgumentException("Conflicting group " + field + ": " + group + " in " + resource);
    }
  }

  String groupName(String group) {
    return groupNames.getOrDefault(group, group);
  }

  String groupDescription(String group) {
    return groupDescriptions.getOrDefault(group, "");
  }

  private static @Nullable String scalar(@Nullable Object value) {
    if (value == null || value instanceof String || value instanceof Number || value instanceof Boolean) {
      return value == null ? null : value.toString();
    }
    throw new IllegalArgumentException("Option values must be scalars");
  }

  static class Hints implements RuntimeHintsRegistrar {

    @Override
    public void registerHints(RuntimeHints hints, @Nullable ClassLoader classLoader) {
      hints.resources().registerPattern(DEFINITIONS);
    }
  }
}
