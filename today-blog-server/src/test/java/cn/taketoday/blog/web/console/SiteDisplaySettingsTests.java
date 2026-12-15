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

import java.util.List;

import cn.taketoday.blog.config.BlogLocaleResolver;
import cn.taketoday.blog.setting.SettingService;
import cn.taketoday.blog.web.WebAPITest;
import infra.beans.factory.annotation.Autowired;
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

  @Test
  void groupsSettingsBeforePaginationAndCombinesNameSearch() {
    int siteCount = (int) settings.settings().stream()
            .filter(setting -> setting.getName().startsWith("site.")).count();
    assertThat(siteCount).isGreaterThan(1);
    mvc.get().uri("/api/console/settings/groups").assertThat().hasStatusOk()
            .bodyJson().extractingPath("$[?(@.group == 'site')].count").isEqualTo(List.of(siteCount));

    mvc.get().uri("/api/console/settings?group=site&size=1&page=1").assertThat().hasStatusOk()
            .bodyJson().extractingPath("$.total").isEqualTo(siteCount);
    mvc.get().uri("/api/console/settings?group=site&name=timezone").assertThat().hasStatusOk()
            .bodyJson().extractingPath("$.data[0].name").isEqualTo(SITE_TIME_ZONE);
    mvc.get().uri("/api/console/settings?group=comment&name=timezone").assertThat().hasStatusOk()
            .bodyJson().extractingPath("$.total").isEqualTo(0);
    mvc.get().uri("/api/console/settings?group=missing").assertThat().hasStatusOk()
            .bodyJson().extractingPath("$.total").isEqualTo(0);
  }

  @Test
  void listsCompleteGroupAndSearchesAcrossGroups() {
    List<String> siteNames = settings.settings().stream().map(setting -> setting.getName())
            .filter(name -> name.startsWith("site.")).toList();
    mvc.get().uri("/api/console/settings/items?group=site&size=1&page=2").assertThat().hasStatusOk()
            .bodyJson().extractingPath("$[*].name").isEqualTo(siteNames);

    var matches = mvc.get().uri("/api/console/settings/items?name=TIME").assertThat().hasStatusOk().bodyJson();
    matches.extractingPath("$[?(@.name == 'site.timezone')].name").isEqualTo(List.of(SITE_TIME_ZONE));
    matches.extractingPath("$[?(@.name == 'maintenance.upgrade.healthTimeoutSeconds')].name")
            .isEqualTo(List.of("maintenance.upgrade.healthTimeoutSeconds"));
    mvc.get().uri("/api/console/settings/items?group=missing").assertThat().hasStatusOk()
            .bodyJson().extractingPath("$[*].name").isEqualTo(List.of());
  }

  @Test
  void exposesDeclaredEnumOptionsAndRejectsClientOverrides() {
    var locale = mvc.get().uri("/api/console/settings/items?group=site&name=locale")
            .assertThat().hasStatusOk().bodyJson();
    locale.extractingPath("$[0].valueType").isEqualTo("enum");
    locale.extractingPath("$[0].allowedValues").isEqualTo(List.of("zh-CN", "en-US"));
    locale.extractingPath("$[0].enumType").isEqualTo("site-language");
    locale.extractingPath("$[0].enumOptions[*].value").isEqualTo(List.of("zh-CN", "en-US"));

    var security = mvc.get().uri("/api/console/settings?group=mail&name=smtp.security")
            .header(BlogLocaleResolver.LOCALE_HEADER, "en-US")
            .assertThat().hasStatusOk().bodyJson();
    security.extractingPath("$.data[0].valueType").isEqualTo("enum");
    security.extractingPath("$.data[0].allowedValues").isEqualTo(List.of("ssl", "starttls", "none"));
    security.extractingPath("$.data[0].enumType").isEqualTo("smtp-security");
    security.extractingPath("$.data[0].enumOptions[2].label").isEqualTo("No encryption");
    security.extractingPath("$.data[0].enumOptions[2].description")
            .isEqualTo("Connect to the SMTP server without encryption.");

    mvc.get().uri("/api/console/settings/items?group=mail&name=smtp.security")
            .header(BlogLocaleResolver.LOCALE_HEADER, "zh-CN").assertThat().hasStatusOk()
            .bodyJson().extractingPath("$[0].enumOptions[2].label").isEqualTo("不加密");

    String original = settings.getSettingValue(SITE_LOCALE);
    mvc.put().uri("/api/console/settings").contentType(MediaType.APPLICATION_JSON)
            .content("""
                    {"name":"site.locale","value":"fr-FR","valueType":"enum","allowedValues":["fr-FR"]}
                    """).assertThat().hasStatus(400);
    assertThat(settings.getSettingValue(SITE_LOCALE)).isEqualTo(original);
  }

  @Test
  void upgradeDefaultsAreManagedByTheUpgradeSettingsPage() {
    mvc.get().uri("/api/console/settings?group=maintenance").assertThat().hasStatusOk()
            .bodyJson().extractingPath("$.total").isEqualTo(4);
    update("maintenance.upgrade.healthTimeoutSeconds", "1", true).assertThat().hasStatus(400);
  }

  @Test
  void rejectsSmtpHostWithoutCredentialsAndKeepsPreviousValue() {
    var response = update("mail.smtp.host", "smtp.example.test", false, "en-US").assertThat().hasStatus(400)
            .hasHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_PROBLEM_JSON.toString()).bodyJson();
    response.extractingPath("$.code").isEqualTo("request.invalid");
    response.extractingPath("$.detail")
            .isEqualTo("Enter a username and a password or app password when SMTP authentication is enabled.");
    assertThat(settings.getSettingValue("mail.smtp.host")).isEmpty();
  }

  @Test
  void smtpPasswordCanBeSavedButIsNeverReturnedBySettingsEndpoints() {
    String key = "mail.smtp.password";
    try {
      update(key, "test-app-password", false).assertThat().hasStatusOk();
      update(key, "test-app-password", true).assertThat().hasStatus(400);
      mvc.get().uri("/api/console/settings?group=mail&name=smtp.password").assertThat().hasStatusOk()
              .bodyJson().extractingPath("$.data[0].value").isEqualTo("");
      mvc.get().uri("/api/console/settings/items?group=mail&name=smtp.password").assertThat().hasStatusOk()
              .bodyJson().extractingPath("$[0].value").isEqualTo("");
      mvc.get().uri("/api/settings").assertThat().hasStatusOk()
              .bodyJson().doesNotHavePath("$['mail.smtp.password']");
    }
    finally {
      update(key, "", false).assertThat().hasStatusOk();
    }
  }

  @Test
  void savesAndPublishesSiteDefaultsWithoutOverwritingThemOnInvalidInput() {
    String locale = settings.getSettingValue(SITE_LOCALE);
    String zone = settings.getSettingValue(SITE_TIME_ZONE);
    try {
      update(SITE_LOCALE, "en-US", true).assertThat().hasStatusOk();
      update(SITE_TIME_ZONE, "America/New_York", true).assertThat().hasStatusOk();
      update(SITE_TIME_ZONE, "+08:00", true).assertThat().hasStatus(400)
              .hasHeader(HttpHeaders.CONTENT_LANGUAGE, "en");
      update(SITE_LOCALE, "fr-FR", true).assertThat().hasStatus(400);
      update(SITE_LOCALE, "zh-CN", false).assertThat().hasStatus(400);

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
      update(SITE_LOCALE, locale, true).assertThat().hasStatusOk();
      update(SITE_TIME_ZONE, zone, true).assertThat().hasStatusOk();
    }
  }

  private MockMvcTester.MockMvcRequestBuilder update(String name, String value, boolean open) {
    return update(name, value, open, "site");
  }

  private MockMvcTester.MockMvcRequestBuilder update(String name, String value, boolean open, String locale) {
    return mvc.put().uri("/api/console/settings").contentType(MediaType.APPLICATION_JSON)
            .header(BlogLocaleResolver.LOCALE_HEADER, locale)
            .content("""
                    {"name":"%s", "value":"%s", "open":%s, "valueType":"string"}
                    """.formatted(name, value, open));
  }

  private void assertLanguage(String expected, String selected, String browser) {
    mvc.get().uri("/api/articles/nonexistent-site-display-options-test")
            .header(BlogLocaleResolver.LOCALE_HEADER, selected)
            .header(HttpHeaders.ACCEPT_LANGUAGE, browser)
            .assertThat().hasStatus(404).hasHeader(HttpHeaders.CONTENT_LANGUAGE, expected);
  }

}
