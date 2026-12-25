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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;

import infra.aot.hint.RuntimeHints;
import infra.aot.hint.predicate.RuntimeHintsPredicates;
import infra.core.io.PathMatchingPatternResourceLoader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/19
 */
class SettingDefinitionsTests {

  @TempDir
  Path directory;

  @Test
  void loadsSettingsFromMultipleModulesWithDefaultConstructor() {
    var definitions = SettingDefinitions.forDefaults();

    assertThat(definitions.find("site.timezone"))
            .extracting(SettingDefinition::defaultValue).isEqualTo("Asia/Shanghai");
    assertThat(definitions.find("maintenance.upgrade.backupTimeoutSeconds"))
            .extracting(SettingDefinition::defaultValue).isEqualTo("600");
    assertThat(definitions.find("maintenance.upgrade.note"))
            .extracting(SettingDefinition::allowNull).isEqualTo(true);
    assertThat(definitions.groups()).extracting(SettingGroup::id).contains("site", "maintenance");
    assertThat(definitions.entries("maintenance")).extracting(SettingDefinition::id)
            .contains("maintenance.upgrade.backupTimeoutSeconds").doesNotContain("site.timezone");
  }

  @Test
  void registersSettingsResourceHint() {
    var hints = new RuntimeHints();
    new SettingDefinitions.Hints().registerHints(hints, null);

    assertThat(RuntimeHintsPredicates.resource().forResource("classpath*:META-INF/today-blog/settings.json")).accepts(hints);
  }

  @Test
  void readsEntriesBeforeGroupMetadataAndMergesResources() throws IOException {
    URL first = resource("first", """
            {
              "site": {
                "entries": [
                  {"id": "site.cache.rate", "name": "缓存比率", "valueType": "number", "defaultValue": 0.1234567890123456789010},
                  {"id": "site.Enabled", "name": "启用站点", "valueType": "bool", "public": true, "defaultValue": true}
                ],
                "name": "站点",
                "description": "站点设置"
              },
              "mail": {"entries": [
                 {"id": "mail.from", "name": "发件人", "valueType": "string", "defaultValue": ""}
              ]},
              "$schema": "settings.schema.json"
            }
            """);
    URL second = resource("second", """
            {"site": {"entries": [
              {"id": "site.token", "name": "令牌", "valueType": "string", "secret": true, "defaultValue": null}
            ]}}
            """);

    SettingDefinitions definitions = load(first, second);

    assertThat(definitions.entries()).extracting(SettingDefinition::id)
            .containsExactly("site.cache.rate", "site.Enabled", "mail.from", "site.token");
    assertThat(definitions.entries("site")).extracting(SettingDefinition::id)
            .containsExactly("site.cache.rate", "site.Enabled", "site.token");
    assertThat(definitions.entries("SITE")).isEmpty();
    assertThat(definitions.entries("unknown")).isEmpty();
    assertThat(definitions.find("site.cache.rate"))
            .extracting(SettingDefinition::defaultValue, SettingDefinition::name)
            .containsExactly("0.1234567890123456789010", "缓存比率");
    var enabled = definitions.find("site.Enabled");
    assertThat(enabled).extracting(SettingDefinition::isPublic).isEqualTo(true);
    assertThat(definitions.find("site.enabled")).isNull();
    assertThat(definitions.findDeclared("SITE.ENABLED")).isSameAs(enabled);
    assertThat(definitions.findSecret("SITE.TOKEN")).extracting(SettingDefinition::name).isEqualTo("令牌");
    assertThat(definitions.groups()).extracting(SettingGroup::id).containsExactly("site", "mail");
    assertThat(definitions.groups()).first().satisfies(group -> {
      assertThat(group.name()).isEqualTo("站点");
      assertThat(group.description()).isEqualTo("站点设置");
      assertThat(group.count()).isEqualTo(3);
      assertThat(group.entries()).isSameAs(definitions.entries("site"));
    });
  }

  @Test
  void supportsListAndMapDefaultValues() throws IOException {
    URL location = resource("structured-values", """
            {"site": {"entries": [
              {"id": "site.navigation", "name": "导航列表", "valueType": "list",
               "defaultValue": ["home", {"id": "archive"}]},
              {"id": "site.labels", "name": "标签映射", "valueType": "map",
               "defaultValue": {"home": "首页"}}
            ]}}
            """);

    SettingDefinitions definitions = load(location);

    assertThat(definitions.find("site.navigation"))
            .satisfies(definition -> {
              assertThat(definition).isNotNull();
              assertThat(definition.valueType()).isEqualTo(SettingValueType.list);
              assertThat(definition.defaultValue()).isEqualTo("[\"home\",{\"id\":\"archive\"}]");
            });
    assertThat(definitions.find("site.labels"))
            .satisfies(definition -> {
              assertThat(definition).isNotNull();
              assertThat(definition.valueType()).isEqualTo(SettingValueType.map);
              assertThat(definition.defaultValue()).isEqualTo("{\"home\":\"首页\"}");
            });
  }

  @Test
  void allowsNullByDefaultForUnconstrainedTextUnlessTheDefinitionRequiresAValue() throws IOException {
    URL location = resource("allow-null", """
            {"site": {"entries": [
              {"id": "site.subtitle", "name": "副标题", "valueType": "string", "defaultValue": "副标题"},
              {"id": "site.description", "name": "简介", "valueType": "string", "defaultValue": null, "allowNull": true},
              {"id": "site.name", "name": "站点名称", "valueType": "string", "defaultValue": "Blog", "allowNull": false},
              {"id": "site.theme", "name": "主题", "valueType": "string", "defaultValue": "",
               "rules": {"allowedValues": ["", "light", "dark"]}}
            ]}}
            """);

    assertThat(load(location).entries("site")).extracting(SettingDefinition::allowNull)
            .containsExactly(true, true, false, false);
  }

  @Test
  void rejectsAllowNullForNonStringSettings() throws IOException {
    URL location = resource("invalid-allow-null", """
            {"site": {"entries": [
              {"id": "site.enabled", "name": "启用站点", "valueType": "bool", "defaultValue": true, "allowNull": true}
            ]}}
            """);

    assertThatIllegalArgumentException().isThrownBy(() -> load(location))
            .withMessageContaining("Invalid definition for site.enabled")
            .withStackTraceContaining("allowNull requires a non-secret string setting without allowedValues");
  }

  @Test
  void rejectsListDefaultsWithTheWrongTopLevelType() throws IOException {
    URL location = resource("wrong-structured-default", """
            {"site": {"entries": [
              {"id": "site.navigation", "name": "导航列表", "valueType": "list",
               "defaultValue": {}}
            ]}}
            """);

    assertThatIllegalArgumentException().isThrownBy(() -> load(location))
            .withMessageContaining("Invalid definition for site.navigation")
            .withStackTraceContaining("List settings require an array defaultValue");
  }

  @Test
  void rejectsMapDefaultsWithTheWrongTopLevelType() throws IOException {
    URL location = resource("wrong-map-default", """
            {"site": {"entries": [
              {"id": "site.labels", "name": "标签映射", "valueType": "map",
               "defaultValue": []}
            ]}}
            """);

    assertThatIllegalArgumentException().isThrownBy(() -> load(location))
            .withMessageContaining("Invalid definition for site.labels")
            .withStackTraceContaining("Map settings require an object defaultValue");
  }

  @Test
  void rejectsDuplicateIdsIgnoringCase() throws IOException {
    URL location = resource("duplicate-id", """
            {"site": {"entries": [
              {"id": "site.enabled", "name": "站点开关", "valueType": "bool", "defaultValue": true},
              {"id": "site.Enabled", "name": "启用站点", "valueType": "bool", "defaultValue": false}
            ]}}
            """);

    assertThatIllegalArgumentException().isThrownBy(() -> load(location))
            .withMessageContaining("Duplicate setting definition: site.Enabled");
  }

  @Test
  void rejectsLegacyGroupFormat() throws IOException {
    URL location = resource("legacy", """
            {"site": {"keys": [], "entries": [
              {"id": "site.title", "name": "站点名称", "valueType": "string", "defaultValue": "Blog"}
            ]}}
            """);

    assertThatIllegalArgumentException().isThrownBy(() -> load(location))
            .withMessageContaining("Cannot parse setting definitions")
            .withStackTraceContaining("Unrecognized property \"keys\"");
  }

  @Test
  void rejectsNullGroup() throws IOException {
    URL location = resource("null-group", """
            {"site": null}
            """);

    assertThatIllegalArgumentException().isThrownBy(() -> load(location))
            .withMessageContaining("Cannot parse setting definitions")
            .withStackTraceContaining("Setting group must be an object: site");
  }

  @ParameterizedTest
  @ValueSource(strings = { "{}", "{\"entries\": null}", "{\"entries\": []}", "{\"keys\": []}" })
  void rejectsGroupsWithoutEntries(String group) throws IOException {
    URL location = resource("invalid-group", """
            {"mail": {"entries": [
              {"id": "mail.host", "name": "邮件服务器", "valueType": "string", "defaultValue": "localhost"}
            ]}, "site": %s}
            """.formatted(group));

    assertThatIllegalArgumentException().isThrownBy(() -> load(location))
            .withMessageContaining("Cannot parse setting definitions")
            .withStackTraceContaining("Group entries must contain at least one setting definition");
  }

  @Test
  void requiresAnIdEvenWhenTheEntryHasADisplayName() throws IOException {
    URL location = resource("missing-id", """
            {"site": {"entries": [{"name": "站点名称", "valueType": "string", "defaultValue": "Blog"}]}}
            """);

    assertThatIllegalArgumentException().isThrownBy(() -> load(location))
            .withMessageContaining("Missing or blank setting id in group site");
  }

  @ParameterizedTest
  @ValueSource(strings = { "", ", \"name\": \"   \"" })
  void requiresANonBlankDisplayName(String nameField) throws IOException {
    URL location = resource("missing-display-name", """
            {"site": {"entries": [{"id": "site.title", "valueType": "string", "defaultValue": "Blog"%s}]}}
            """.formatted(nameField));

    assertThatIllegalArgumentException().isThrownBy(() -> load(location))
            .withMessageContaining("Invalid display name: site.title");
  }

  @ParameterizedTest
  @ValueSource(strings = { "smtp.port", "site.list.size" })
  void rejectsIdsOutsideTheDeclaredGroup(String id) throws IOException {
    URL location = resource("wrong-group", """
            {"mail": {"entries": [{"id": "%s", "valueType": "number", "defaultValue": 465}]}}
            """.formatted(id));

    assertThatIllegalArgumentException().isThrownBy(() -> load(location))
            .withMessageContaining("Setting id " + id + " does not match group mail");
  }

  @Test
  void rejectsTrailingContentAfterSettingsObject() throws IOException {
    URL location = resource("trailing", """
            {"site": {"entries": [{"id": "site.enabled", "valueType": "bool", "defaultValue": true}]}}
            {}
            """);

    assertThatIllegalArgumentException().isThrownBy(() -> load(location))
            .withMessageContaining("Cannot parse setting definitions")
            .withStackTraceContaining("Trailing token");
  }

  @Test
  void rejectsDuplicateFieldsInsideAnEntry() throws IOException {
    URL location = resource("duplicate", """
            {"site": {"entries": [
              {"id": "site.enabled", "valueType": "bool", "defaultValue": true, "defaultValue": false}
            ]}}
            """);

    assertThatIllegalArgumentException().isThrownBy(() -> load(location))
            .withMessageContaining("Cannot parse setting definitions")
            .withStackTraceContaining("Duplicate Object property \"defaultValue\"");
  }

  @Test
  void rejectsMissingDefaultValueForSecretSettings() throws IOException {
    URL location = resource("missing-default", """
            {"site": {"entries": [{"id": "site.token", "valueType": "string", "secret": true}]}}
            """);

    assertThatIllegalArgumentException().isThrownBy(() -> load(location))
            .withMessageContaining("Missing defaultValue: site.token");
  }

  @ParameterizedTest
  @ValueSource(strings = { "\"public\": \"true\"", "\"secret\": null", "\"allowNull\": null", "\"rules\": null",
          "\"rules\": {\"maxLength\": \"4\"}", "\"rules\": {\"allowedValues\": [1]}" })
  void rejectsCoercionAndExplicitNulls(String field) throws IOException {
    URL location = resource("invalid-entry", """
            {"site": {"entries": [{"id": "site.title", "valueType": "string", "defaultValue": "Blog", %s}]}}
            """.formatted(field));

    assertThatIllegalArgumentException().isThrownBy(() -> load(location))
            .withMessageContaining("Cannot parse setting definitions");
  }

  private URL resource(String module, String content) throws IOException {
    Path root = directory.resolve(module);
    Path file = root.resolve("META-INF/today-blog/settings.json");
    Files.createDirectories(file.getParent());
    Files.writeString(file, content);
    return root.toUri().toURL();
  }

  private static SettingDefinitions load(URL... roots) throws IOException {
    try (var classLoader = new URLClassLoader(roots, null)) {
      return new SettingDefinitions(new PathMatchingPatternResourceLoader(classLoader));
    }
  }

}
