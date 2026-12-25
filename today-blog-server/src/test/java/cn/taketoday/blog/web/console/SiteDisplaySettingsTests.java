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

import java.io.StringWriter;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import cn.taketoday.blog.config.BlogConfig;
import cn.taketoday.blog.config.BlogLocaleResolver;
import cn.taketoday.blog.config.CommentConfig;
import cn.taketoday.blog.model.Blogger;
import cn.taketoday.blog.model.Sitemap;
import cn.taketoday.blog.model.feed.Atom;
import cn.taketoday.blog.model.feed.Rss;
import cn.taketoday.blog.setting.SettingService;
import cn.taketoday.blog.setting.SettingEntry;
import cn.taketoday.blog.util.ObjectUtils;
import cn.taketoday.blog.web.WebAPITest;
import freemarker.template.Configuration;
import infra.beans.factory.annotation.Autowired;
import infra.core.env.ConfigurableEnvironment;
import infra.http.HttpHeaders;
import infra.http.MediaType;
import infra.test.web.mock.assertj.MockMvcTester;
import org.junit.jupiter.api.Test;

import static cn.taketoday.blog.setting.SettingService.SITE_LOCALE;
import static cn.taketoday.blog.setting.SettingService.SITE_TIME_ZONE;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/11/19
 */
@WebAPITest
class SiteDisplaySettingsTests {

  @Autowired
  MockMvcTester mvc;

  @Autowired
  SettingService settings;

  @Autowired
  ConfigurableEnvironment environment;

  @Autowired
  BlogConfig blogConfig;

  @Autowired
  CommentConfig commentConfig;

  @Test
  void bindsSettingsWithoutRegisteringAnEnvironmentPropertySource() {
    String originalName = settings.getSettingValue("site.name");
    String originalCheck = settings.getSettingValue("comment.check");
    String deploymentName = environment.getProperty("site.name");
    assertThat(environment.getPropertySources().contains("settingsMap")).isFalse();
    assertThat(blogConfig.name).isEqualTo(originalName);
    assertThat(commentConfig.isCheck()).isEqualTo(Boolean.parseBoolean(originalCheck));
    try {
      update("site.name", "测试博客名称").assertThat().hasStatusOk();
      boolean check = !Boolean.parseBoolean(originalCheck);
      update("comment.check", Boolean.toString(check)).assertThat().hasStatusOk();
      assertThat(blogConfig.name).isEqualTo("测试博客名称");
      assertThat(commentConfig.isCheck()).isEqualTo(check);
      assertThat(environment.getProperty("site.name")).isEqualTo(deploymentName);
    }
    finally {
      update("site.name", originalName).assertThat().hasStatusOk();
      update("comment.check", originalCheck).assertThat().hasStatusOk();
    }
  }

  @Test
  void returnsGroupMetadataFromDefinitions() {
    int siteCount = settings.listSettingsByGroup("site").size();
    assertThat(siteCount).isGreaterThan(1);
    var groups = mvc.get().uri("/api/console/settings/groups").assertThat().hasStatusOk().bodyJson();
    groups.extractingPath("$[?(@.id == 'site')].count").isEqualTo(List.of(siteCount));
    groups.extractingPath("$[?(@.id == 'mail')].description")
            .isEqualTo(List.of("配置站点发信使用的 SMTP 服务。"));
    groups.extractingPath("$[*].group").isEqualTo(List.of());
    groups.extractingPath("$[*].entries").isEqualTo(List.of());
  }

  @Test
  void listsCompleteGroupAndSearchesAcrossGroups() {
    List<String> siteIds = settings.listSettingsByGroup("site").stream().map(SettingEntry::id).toList();
    mvc.get().uri("/api/console/settings?group=site&name=timezone&size=1&page=2").assertThat().hasStatusOk()
            .bodyJson().extractingPath("$[*].id").isEqualTo(siteIds);

    var matches = mvc.get().uri("/api/console/settings?name=TIME").assertThat().hasStatusOk().bodyJson();
    matches.extractingPath("$[?(@.id == 'site.timezone')].id").isEqualTo(List.of(SITE_TIME_ZONE));
    matches.extractingPath("$[?(@.id == 'maintenance.upgrade.healthTimeoutSeconds')].id")
            .isEqualTo(List.of("maintenance.upgrade.healthTimeoutSeconds"));
    var byName = mvc.get().uri("/api/console/settings").param("name", "评论审核")
            .assertThat().hasStatusOk().bodyJson();
    byName.extractingPath("$[*].id").isEqualTo(List.of("comment.check"));
    byName.extractingPath("$[0].name").isEqualTo("评论审核");
    byName.doesNotHavePath("$[0].label");
    mvc.get().uri("/api/console/settings?group=missing&name=timezone").assertThat().hasStatusOk()
            .bodyJson().extractingPath("$[*].id").isEqualTo(List.of());
  }

  @Test
  void exposesWhichSettingsCanBeClearedAndReportsTheRequiredField() {
    var site = mvc.get().uri("/api/console/settings?group=site").assertThat().hasStatusOk().bodyJson();
    site.extractingPath("$[?(@.id == 'site.icp')].allowNull").isEqualTo(List.of(true));
    site.extractingPath("$[?(@.id == 'site.cdn')].allowNull").isEqualTo(List.of(true));
    site.extractingPath("$[?(@.id == 'site.subTitle')].allowNull").isEqualTo(List.of(true));
    site.extractingPath("$[?(@.id == 'site.name')].allowNull").isEqualTo(List.of(false));
    site.extractingPath("$[?(@.id == 'site.host')].allowNull").isEqualTo(List.of(false));

    String original = settings.getSettingValue("site.name");
    var invalid = updateBatch(Map.of("site.name", " \t"))
            .header(BlogLocaleResolver.LOCALE_HEADER, "zh-CN").assertThat().hasStatus(400).bodyJson();
    invalid.extractingPath("$.errors[0].field").isEqualTo("site.name");
    invalid.extractingPath("$.errors[0].code").isEqualTo("setting.value.required");
    invalid.extractingPath("$.errors[0].detail").isEqualTo("设置项 site.name 不能为空。");
    updateBatch(Collections.singletonMap("site.name", null)).assertThat().hasStatus(400)
            .bodyJson().extractingPath("$.errors[0].field").isEqualTo("site.name");
    assertThat(settings.getSettingValue("site.name")).isEqualTo(original);
  }

  @Test
  void appliesExplicitNullWithoutTreatingAMissingValueAsAnUpdate() {
    String original = settings.getSettingValue("site.cdn");
    String cdn = "https://cdn.example.test";
    try {
      update("site.cdn", cdn).assertThat().hasStatusOk();
      mvc.put().uri("/api/console/settings").contentType(MediaType.APPLICATION_JSON)
              .content("""
                      {"id":"site.cdn"}
                      """).assertThat().hasStatus(400);
      assertThat(blogConfig.cdn).isEqualTo(cdn);

      updateBatch(Collections.singletonMap("site.cdn", null)).assertThat().hasStatus(204);
      assertThat(settings.publicSettings()).containsEntry("site.cdn", null);
      assertThat(blogConfig.cdn).isNull();
      mvc.get().uri("/api/console/settings?name=site.cdn").assertThat().hasStatusOk()
              .bodyJson().doesNotHavePath("$[0].value");

      update("site.cdn", "").assertThat().hasStatusOk();
      mvc.get().uri("/api/console/settings?name=site.cdn").assertThat().hasStatusOk()
              .bodyJson().extractingPath("$[0].value").isEqualTo("");
      mvc.put().uri("/api/console/settings").contentType(MediaType.APPLICATION_JSON)
              .content("""
                      {"id":"site.cdn","value":null}
                      """).assertThat().hasStatusOk();
      assertThat(settings.publicSettings()).containsEntry("site.cdn", null);
    }
    finally {
      settings.update("site.cdn", original);
    }
  }

  @Test
  void rendersFeedsAndSitemapWithUnsetTextSettings() throws Exception {
    var configuration = new Configuration(Configuration.VERSION_2_3_31);
    configuration.setClassLoaderForTemplateLoading(getClass().getClassLoader(), "templates");
    var values = new HashMap<String, String>();
    values.put("site.name", "Test blog");
    values.put("site.host", "https://blog.example.test");
    values.put("site.subTitle", null);
    values.put("site.version", null);
    values.put("site.copyright", null);
    values.put("site.cdn", null);
    var blogger = new Blogger();
    blogger.setName("Owner");
    blogger.setEmail("owner@example.test");
    var sitemap = new Sitemap();
    sitemap.addUrl(Sitemap.newURL(0.9f, "/articles/cover", "2026-12-25", "daily", "/cover.png"));
    var model = Map.of("settings", values, "author", blogger, "rss", new Rss(), "atom", new Atom(), "sitemap", sitemap);

    var rss = new StringWriter();
    configuration.getTemplate("rss.ftl").process(model, rss);
    assertThat(rss.toString()).contains("<description></description>", "<generator></generator>");

    var atom = new StringWriter();
    configuration.getTemplate("atom.ftl").process(model, atom);
    assertThat(atom.toString()).contains("<subtitle></subtitle>", "<generator></generator>");

    var xml = new StringWriter();
    configuration.getTemplate("sitemap.ftl").process(model, xml);
    assertThat(xml.toString()).contains("<image:loc>https://blog.example.test/cover.png</image:loc>");
  }

  @Test
  void exposesDeclaredEnumOptionsAndRejectsClientOverrides() {
    var locale = mvc.get().uri("/api/console/settings?name=site.locale")
            .header(BlogLocaleResolver.LOCALE_HEADER, "en-US")
            .assertThat().hasStatusOk().bodyJson();
    locale.extractingPath("$[0].valueType").isEqualTo("enum");
    locale.extractingPath("$[0].allowedValues").isEqualTo(List.of("zh-CN", "en-US"));
    locale.extractingPath("$[0].enumType").isEqualTo("site-language");
    locale.extractingPath("$[0].enumOptions[*].name").isEqualTo(List.of("SIMPLIFIED_CHINESE", "ENGLISH"));
    locale.extractingPath("$[0].enumOptions[*].value").isEqualTo(List.of("zh-CN", "en-US"));
    locale.extractingPath("$[0].enumOptions[0].description").isEqualTo("Display the interface in Simplified Chinese.");
    locale.extractingPath("$[0].description").isEqualTo("站点默认语言（zh-CN 或 en-US）");
    locale.doesNotHavePath("$[0].updateAt");

    var security = mvc.get().uri("/api/console/settings?name=mail.smtp.security")
            .header(BlogLocaleResolver.LOCALE_HEADER, "en-US")
            .assertThat().hasStatusOk().bodyJson();
    security.extractingPath("$[0].valueType").isEqualTo("enum");
    security.extractingPath("$[0].allowedValues").isEqualTo(List.of("ssl", "starttls", "none"));
    security.extractingPath("$[0].enumType").isEqualTo("smtp-security");
    security.extractingPath("$[0].enumOptions[*].name").isEqualTo(List.of("SSL", "STARTTLS", "NONE"));
    security.extractingPath("$[0].enumOptions[0].description").isEqualTo("Use TLS from the start of the connection.");
    security.extractingPath("$[0].enumOptions[2].label").isEqualTo("No encryption");
    security.extractingPath("$[0].enumOptions[2].description")
            .isEqualTo("Connect to the SMTP server without encryption.");

    mvc.get().uri("/api/console/settings?name=mail.smtp.security")
            .header(BlogLocaleResolver.LOCALE_HEADER, "zh-CN").assertThat().hasStatusOk()
            .bodyJson().extractingPath("$[0].enumOptions[2].label").isEqualTo("不加密");

    String original = settings.getSettingValue(SITE_LOCALE);
    mvc.put().uri("/api/console/settings").contentType(MediaType.APPLICATION_JSON)
            .content("""
                    {"id":"site.locale","value":"fr-FR","valueType":"enum","allowedValues":["fr-FR"]}
                    """).assertThat().hasStatus(400);
    assertThat(settings.getSettingValue(SITE_LOCALE)).isEqualTo(original);
  }

  @Test
  void upgradeDefaultsAreManagedByTheUpgradeSettingsPage() {
    mvc.get().uri("/api/console/settings?group=maintenance").assertThat().hasStatusOk()
            .bodyJson().extractingPath("$.length()").isEqualTo(4);
    update("maintenance.upgrade.healthTimeoutSeconds", "1").assertThat().hasStatus(400);
  }

  @Test
  void reportsSpecificValidationErrorsForMailSettings() {
    var host = updateBatch(Map.of("mail.smtp.host", "https://smtp.example.test"))
            .header(BlogLocaleResolver.LOCALE_HEADER, "zh-CN").assertThat().hasStatus(400).bodyJson();
    host.extractingPath("$.code").isEqualTo("request.invalid");
    host.extractingPath("$.detail")
            .isEqualTo("请输入 SMTP 服务器的主机名或 IP 地址（如 smtp.example.com），最多 253 个字符。");
    host.extractingPath("$.errors[0].field").isEqualTo("mail.smtp.host");

    var from = updateBatch(Map.of("mail.from", "not-an-email"))
            .header(BlogLocaleResolver.LOCALE_HEADER, "en-US").assertThat().hasStatus(400).bodyJson();
    from.extractingPath("$.code").isEqualTo("request.invalid");
    from.extractingPath("$.detail")
            .isEqualTo("Enter a valid sender address, such as sender@example.com or Site Notifications <sender@example.com>.");
    from.extractingPath("$.errors[0].field").isEqualTo("mail.from");
  }

  @Test
  void rejectsSmtpHostWithoutCredentialsAndKeepsPreviousValue() {
    String original = settings.getSettingValue("mail.smtp.host");
    var response = update("mail.smtp.host", "smtp.example.test", "en-US").assertThat().hasStatus(400)
            .hasHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_PROBLEM_JSON.toString()).bodyJson();
    response.extractingPath("$.code").isEqualTo("request.invalid");
    response.extractingPath("$.detail")
            .isEqualTo("Enter a username and a password or app password when SMTP authentication is enabled.");
    assertThat(settings.getSettingValue("mail.smtp.host")).isEqualTo(original);
  }

  @Test
  void updatesSettingsAcrossGroupsAndLeavesAllValuesIntactOnValidationFailure() {
    String originalName = settings.getSettingValue("site.name");
    String originalCheck = settings.getSettingValue("comment.check");
    String updatedCheck = Boolean.toString(!Boolean.parseBoolean(originalCheck));
    try {
      updateBatch(Map.of("site.name", "Batch name", "comment.check", "invalid")).assertThat().hasStatus(400);
      assertThat(settings.getSettingValue("site.name")).isEqualTo(originalName);
      assertThat(settings.getSettingValue("comment.check")).isEqualTo(originalCheck);

      updateBatch(Map.of("site.name", "Batch name", "comment.check", updatedCheck)).assertThat().hasStatus(204);
      assertThat(blogConfig.name).isEqualTo("Batch name");
      assertThat(commentConfig.isCheck()).isEqualTo(Boolean.parseBoolean(updatedCheck));
    }
    finally {
      settings.update(Map.of("site.name", originalName, "comment.check", originalCheck));
    }
  }

  @Test
  void rejectsSecretsAndDedicatedSettingsInAnOrdinaryBatch() {
    String original = settings.getSettingValue("site.name");
    for (String name : List.of("mail.smtp.password", "auth.passkey.enabled", "frontend.cache.presets",
            "maintenance.upgrade.healthTimeoutSeconds", "unknown.setting")) {
      updateBatch(Map.of("site.name", "Must not be saved", name, "blocked")).assertThat().hasStatus(400);
      assertThat(settings.getSettingValue("site.name")).isEqualTo(original);
    }
  }

  @Test
  void ordinarySettingsEndpointsCannotWriteOrExposeSecrets() {
    update("mail.smtp.password", "blocked").assertThat().hasStatus(400);
    var password = mvc.get().uri("/api/console/settings?name=mail.smtp.password").assertThat().hasStatusOk().bodyJson();
    password.doesNotHavePath("$[0].value");
    password.doesNotHavePath("$[0].defaultValue");
    password.extractingPath("$[0].hasDefault").isEqualTo(false);
    password.extractingPath("$[0].open").isEqualTo(false);
    password.extractingPath("$[0].secret").isEqualTo(true);
    password.extractingPath("$[0].configured").isEqualTo(false);
    mvc.get().uri("/api/settings").assertThat().hasStatusOk()
            .bodyJson().doesNotHavePath("$['mail.smtp.password']");
  }

  @Test
  void previewsAndRestoresASettingOnlyWhenThePreviewStillMatches() {
    String original = settings.getSettingValue(SITE_TIME_ZONE);
    try {
      update(SITE_TIME_ZONE, "UTC").assertThat().hasStatusOk();
      var preview = mvc.get().uri("/api/console/settings?name=site.timezone")
              .assertThat().hasStatusOk().bodyJson();
      preview.extractingPath("$[0].value").isEqualTo("UTC");
      preview.extractingPath("$[0].defaultValue").isEqualTo("Asia/Shanghai");
      preview.extractingPath("$[0].hasDefault").isEqualTo(true);
      assertThat(settings.getSettingValue(SITE_TIME_ZONE)).isEqualTo("UTC");

      update(SITE_TIME_ZONE, "Europe/Paris").assertThat().hasStatusOk();
      restoreDefault(SITE_TIME_ZONE, "UTC", "Asia/Shanghai").assertThat().hasStatus(409);
      restoreDefault(SITE_TIME_ZONE, "Europe/Paris", "UTC").assertThat().hasStatus(409);
      assertThat(settings.getSettingValue(SITE_TIME_ZONE)).isEqualTo("Europe/Paris");

      restoreDefault(SITE_TIME_ZONE, "Europe/Paris", "Asia/Shanghai").assertThat().hasStatusOk();
      mvc.get().uri("/api/settings").assertThat().hasStatusOk().bodyJson()
              .extractingPath("$['site.timezone']").isEqualTo("Asia/Shanghai");
    }
    finally {
      update(SITE_TIME_ZONE, original).assertThat().hasStatusOk();
    }
  }

  @Test
  void requiresSettingIdForWrites() {
    String current = settings.getSettingValue(SITE_TIME_ZONE);
    mvc.put().uri("/api/console/settings").contentType(MediaType.APPLICATION_JSON)
            .content("""
                    {"name":"site.timezone","value":"%s"}
                    """.formatted(current)).assertThat().hasStatus(400);
    mvc.put().uri("/api/console/settings/default").contentType(MediaType.APPLICATION_JSON)
            .content("""
                    {"name":"site.timezone","currentValue":"%s","defaultValue":"Asia/Shanghai"}
                    """.formatted(current)).assertThat().hasStatus(400);
  }

  @Test
  void rejectsRestoringSecretsDedicatedSettingsAndUnknownKeysThroughGeneralSettings() {
    for (String id : List.of("mail.smtp.password", "auth.passkey.enabled", "frontend.cache.presets",
            "maintenance.upgrade.healthTimeoutSeconds", "unknown.setting")) {
      restoreDefault(id, "ignored", "ignored").assertThat().hasStatus(400);
    }
  }

  @Test
  void savesAndPublishesSiteDefaultsWithoutOverwritingThemOnInvalidInput() {
    String locale = settings.getSettingValue(SITE_LOCALE);
    String zone = settings.getSettingValue(SITE_TIME_ZONE);
    try {
      update(SITE_LOCALE, "en-US").assertThat().hasStatusOk();
      update(SITE_TIME_ZONE, "America/New_York").assertThat().hasStatusOk();
      update(SITE_TIME_ZONE, "+08:00").assertThat().hasStatus(400)
              .hasHeader(HttpHeaders.CONTENT_LANGUAGE, "en");
      update(SITE_LOCALE, "fr-FR").assertThat().hasStatus(400);

      assertThat(settings.getSettingValue(SITE_LOCALE)).isEqualTo("en-US");
      assertThat(settings.getSettingValue(SITE_TIME_ZONE)).isEqualTo("America/New_York");
      mvc.get().uri("/api/settings").assertThat().hasStatusOk().bodyJson()
              .extractingPath("$['site.timezone']").isEqualTo("America/New_York");

      assertLanguage("en", "site", "zh-CN");
      assertLanguage("zh-CN", "zh-CN", "en-US");
      assertLanguage("zh-CN", "invalid", "fr;q=1,en;q=0.1,zh-CN;q=0.9");
      assertLanguage("en", "invalid", "fr,zh;q=0");
    }
    finally {
      update(SITE_LOCALE, locale).assertThat().hasStatusOk();
      update(SITE_TIME_ZONE, zone).assertThat().hasStatusOk();
    }
  }

  private MockMvcTester.MockMvcRequestBuilder update(String id, String value) {
    return update(id, value, "site");
  }

  private MockMvcTester.MockMvcRequestBuilder updateBatch(Map<String, String> changes) {
    return mvc.put().uri("/api/console/settings/batch").contentType(MediaType.APPLICATION_JSON)
            .content(ObjectUtils.getSharedMapper().writeValueAsString(changes));
  }

  private MockMvcTester.MockMvcRequestBuilder restoreDefault(String id, String currentValue, String defaultValue) {
    return mvc.put().uri("/api/console/settings/default").contentType(MediaType.APPLICATION_JSON)
            .content("""
                    {"id":"%s", "currentValue":"%s", "defaultValue":"%s"}
                    """.formatted(id, currentValue, defaultValue));
  }

  private MockMvcTester.MockMvcRequestBuilder update(String id, String value, String locale) {
    return mvc.put().uri("/api/console/settings").contentType(MediaType.APPLICATION_JSON)
            .header(BlogLocaleResolver.LOCALE_HEADER, locale)
            .content("""
                    {"id":"%s", "value":"%s"}
                    """.formatted(id, value));
  }

  private void assertLanguage(String expected, String selected, String browser) {
    mvc.get().uri("/api/articles/nonexistent-site-display-options-test")
            .header(BlogLocaleResolver.LOCALE_HEADER, selected)
            .header(HttpHeaders.ACCEPT_LANGUAGE, browser)
            .assertThat().hasStatus(404).hasHeader(HttpHeaders.CONTENT_LANGUAGE, expected);
  }

}
