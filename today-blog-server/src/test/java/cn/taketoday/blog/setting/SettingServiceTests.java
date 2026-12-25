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

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import cn.taketoday.blog.mail.MailSettingPolicy;
import cn.taketoday.blog.mail.MailSettings;
import cn.taketoday.blog.problem.ProblemException;
import infra.beans.factory.BeanFactory;
import infra.context.ApplicationEventPublisher;
import infra.core.env.ConfigurableEnvironment;
import infra.jdbc.RepositoryManager;
import infra.jdbc.core.JdbcTemplate;
import infra.jdbc.datasource.DataSourceTransactionManager;
import infra.jdbc.datasource.DriverManagerDataSource;
import infra.mail.javamail.JavaMailSenderImpl;
import infra.mariadb4j.DBConfigurationBuilder;
import infra.mariadb4j.MariaDB;
import infra.persistence.support.DefaultEntityManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/09
 */
class SettingServiceTests {

  @TempDir
  Path temp;

  static MariaDB database;

  static JdbcTemplate jdbc;

  static DataSourceTransactionManager transactions;

  static DefaultEntityManager entities;

  @BeforeAll
  static void startDatabase() throws Exception {
    database = MariaDB.newEmbeddedDB(DBConfigurationBuilder.newBuilder().setPort(0)
            .setSocket("/tmp/blog-settings-" + UUID.randomUUID() + ".sock").build());
    database.start();
    database.createDB("setting_test");
    String url = "jdbc:mysql://localhost:" + database.getConfiguration().getPort() + "/setting_test?serverTimezone=UTC";
    var dataSource = new DriverManagerDataSource(url, "root", "");
    jdbc = new JdbcTemplate(dataSource);
    transactions = new DataSourceTransactionManager(dataSource);
    entities = new DefaultEntityManager(new RepositoryManager(dataSource, transactions));
    jdbc.execute("""
            create table t_setting (
                name varchar(255) character set utf8mb4 collate utf8mb4_bin not null primary key,
                value text
            )
            """);
  }

  @AfterAll
  static void stopDatabase() throws Exception {
    if (database != null) {
      database.stop();
    }
  }

  @BeforeEach
  void clearSettings() {
    jdbc.update("delete from t_setting");
  }

  @Test
  void initializesMissingSettingsWithoutOverwritingStoredValues() {
    jdbc.update("""
            insert into t_setting (name, value)
            values ('comment.check', 'false'), ('SITE.LOCALE', 'en-US'), ('legacy', '保留'),
                   ('site.name', ''), ('site.description', null)
            """);

    var service = startService();
    assertThat(service.getSettingsMap()).containsEntry("site.locale", "en-US")
            .containsEntry("maintenance.upgrade.backupTimeoutSeconds", "600")
            .containsEntry("legacy", "保留").containsEntry("site.name", "")
            .containsEntry("site.description", null).doesNotContainKeys("SITE.LOCALE", "site._description");
    assertThat(service.searchSettings("site.locale")).singleElement().satisfies(setting -> {
      assertThat(setting.definition()).isNotNull().satisfies(definition -> {
        assertThat(definition.description()).isEqualTo("站点默认语言（zh-CN 或 en-US）");
        assertThat(definition.valueType()).isEqualTo(SettingValueType.enumeration);
      });
    });
    assertThat(service.getSettingValue("site.timezone")).isEqualTo("Asia/Shanghai");
    var definitions = SettingDefinitions.forDefaults();
    assertThat(entities.find(SettingEntity.class)).extracting(SettingEntity::getName)
            .contains("legacy")
            .containsAll(definitions.entries().stream().map(SettingDefinition::id).toList())
            .hasSize(definitions.entries().size() + 1);
    assertThat(entities.findById(SettingEntity.class, "site.timezone").getValue()).isEqualTo("Asia/Shanghai");
    assertThat(entities.findById(SettingEntity.class, "site.locale").getValue()).isEqualTo("en-US");
    assertThat(entities.findById(SettingEntity.class, "SITE.LOCALE")).isNull();
    assertThat(entities.findById(SettingEntity.class, "mail.smtp.password").getValue()).isNull();
    assertThat(service.publicSettings()).containsEntry("comment.check", "false").doesNotContainKey("legacy");
    assertThat(service.listSettingsByGroup(".")).isEmpty();
    assertThat(service.searchSettings("legacy")).isEmpty();
    assertThat(service.searchSettings(null)).extracting(SettingEntry::id).doesNotContain("legacy");
    service.update(Map.of("site.locale", "zh-CN"));
    assertThat(entities.findById(SettingEntity.class, "site.locale").getValue()).isEqualTo("zh-CN");
    assertThat(startService().getSettingsMap()).isEqualTo(service.getSettingsMap());
    assertThat(entities.count(SettingEntity.class).intValue()).isEqualTo(definitions.entries().size() + 1);
  }

  @Test
  void updatesExistingSettingsWithoutInsertingDuplicateRows() {
    jdbc.update("insert into t_setting (name, value) values ('comment.check', 'false'), ('site.name', '原名称')");
    var service = startService();
    int rowCount = entities.count(SettingEntity.class).intValue();

    service.update(Map.of("site.name", "批量更新"));
    service.update("site.name", "单项更新");
    service.update("site.name", "再次更新");

    assertThat(service.getSettingsMap()).containsEntry("site.name", "再次更新")
            .containsEntry("comment.check", "false");
    assertThat(service.publicSettings()).containsEntry("site.name", "再次更新");
    assertThat(entities.count(SettingEntity.class).intValue()).isEqualTo(rowCount);
    assertThat(entities.findById(SettingEntity.class, "site.name").getValue()).isEqualTo("再次更新");
    assertThat(startService().getSettingsMap()).isEqualTo(service.getSettingsMap());
  }

  @Test
  void initializesFrontendCachePresetsAsAPrivateSetting() {
    var service = startService();
    assertThat(service.getSettingValue("frontend.cache.presets")).isEqualTo("{}");
    assertThat(service.publicSettings()).doesNotContainKey("frontend.cache.presets");

    assertThatThrownBy(() -> service.update(Map.of("frontend.cache.presets", "[]")))
            .isInstanceOf(ProblemException.class);
    assertThatThrownBy(() -> service.update(Map.of("frontend.cache.presets", "invalid-json")))
            .isInstanceOf(ProblemException.class);
    service.update(Map.of("frontend.cache.presets", "{\"upload\":\"1h\"}"));
    assertThat(startService().getSettingValue("frontend.cache.presets")).isEqualTo("{\"upload\":\"1h\"}");
  }

  @Test
  void allowsDeclaredOptionalSettingsToBeClearedAndRestoredToTheirDefaults() {
    var service = startService();

    service.update(Map.of("site.cdn", "https://cdn.example.test", "site.icp", "备案号", "site.description", "简介"));
    service.update(Map.of("site.cdn", "", "site.icp", "", "site.description", "", "site.subTitle", ""));

    assertThat(startService().publicSettings()).containsEntry("site.cdn", "").containsEntry("site.icp", "")
            .containsEntry("site.description", "").containsEntry("site.subTitle", "");
    service.update("site.cdn", null);
    service.restoreDefault("site.description", "", null);
    assertThat(startService().publicSettings()).containsEntry("site.cdn", null).containsEntry("site.description", null);
  }

  @Test
  void reportsStructuredSettingValidationFieldWithoutPersistingTheBatch() {
    var service = startService();
    String name = service.getSettingValue("site.name");
    String presets = service.getSettingValue("frontend.cache.presets");

    assertThatThrownBy(() -> service.update(Map.of("site.name", "未保存的站点名称",
            "frontend.cache.presets", "{\"upload\":\"1h\",\"upload\":\"1d\"}")))
            .isInstanceOfSatisfying(ProblemException.class, error -> {
              assertThat(error.getField()).isEqualTo("frontend.cache.presets");
              assertThat(error.getDetail()).isEqualTo("setting.value.map");
            });
    assertThat(service.getSettingsMap()).containsEntry("site.name", name).containsEntry("frontend.cache.presets", presets);
    assertThat(entities.findById(SettingEntity.class, "site.name").getValue()).isEqualTo(name);
    assertThat(entities.findById(SettingEntity.class, "frontend.cache.presets").getValue()).isEqualTo(presets);
  }

  @Test
  void persistsPrivateSmtpSettingsAndUsesUpdatesForNextDelivery() throws Exception {
    Path keys = temp.toRealPath().resolve("settings.keys");
    Files.createFile(keys, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
    Files.writeString(keys, "active=test\nkey.test=" + Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[32]) + "\n");
    keyFile = keys.toString();
    var service = startService();
    var mail = new MailSettings(service);
    assertThat(mail.delivery()).isNull();

    service.updateWithSecrets(Map.of("mail.smtp.host", "smtp.example.test", "mail.smtp.port", "587",
            "mail.smtp.security", "starttls", "mail.smtp.username", "blog@example.test"),
            Map.of("mail.smtp.password", "smtp-test-one"));
    var delivery = mail.delivery();
    var sender = (JavaMailSenderImpl) delivery.sender();
    assertThat(sender.getHost()).isEqualTo("smtp.example.test");
    assertThat(sender.getPort()).isEqualTo(587);
    assertThat(sender.getUsername()).isEqualTo("blog@example.test");
    assertThat(sender.getPassword()).isEqualTo("smtp-test-one");
    assertThat(sender.getJavaMailProperties()).containsEntry("mail.smtp.starttls.required", "true");
    assertThat(delivery.from()).isEqualTo("blog@example.test");

    assertThatThrownBy(() -> service.update(Map.of("mail.smtp.port", "65536"))).isInstanceOf(ProblemException.class);
    assertThatThrownBy(() -> service.update(Map.of("mail.smtp.security", "none")))
            .isInstanceOf(ProblemException.class);
    String previousSecret = entities.findById(SettingEntity.class, "mail.smtp.password").getValue();
    assertThatThrownBy(() -> service.updateWithSecrets(Map.of("mail.smtp.security", "none"),
            Map.of("mail.smtp.password", "rejected-fixture"))).isInstanceOf(ProblemException.class);
    assertThat(service.getSettingValue("mail.smtp.security")).isEqualTo("starttls");
    assertThat(entities.findById(SettingEntity.class, "mail.smtp.password").getValue()).isEqualTo(previousSecret);

    service.updateWithSecrets(Map.of("mail.from", "notify@example.test"), Map.of("mail.smtp.password", "smtp-test-two"));
    String stored = entities.findById(SettingEntity.class, "mail.smtp.password").getValue();
    assertThat(stored).startsWith("enc:v1:test:").doesNotContain("smtp-test-two");
    assertThat(mail.delivery().from()).isEqualTo("notify@example.test");
    assertThat(((JavaMailSenderImpl) mail.delivery().sender()).getPassword()).isEqualTo("smtp-test-two");

    var restored = startService();
    assertThat(restored.getSettingsMap()).doesNotContainKey("mail.smtp.password");
    assertThat(restored.publicSettings()).doesNotContainKeys("mail.smtp.host", "mail.smtp.username", "mail.smtp.password");
    assertThat(restored.searchSettings("mail.smtp.password")).singleElement().satisfies(setting -> {
              assertThat(setting.definition()).isNotNull().satisfies(definition -> {
                assertThat(definition.secret()).isTrue();
                assertThat(definition.isPublic()).isFalse();
              });
              assertThat(setting.value()).isNull();
              assertThat(setting.configured()).isTrue();
            });
    var restoredMail = new MailSettings(restored);
    assertThat(((JavaMailSenderImpl) restoredMail.delivery().sender()).getPassword())
            .isEqualTo("smtp-test-two");

    service.update(Map.of("mail.smtp.host", "another.example.test"));
    assertThat(((JavaMailSenderImpl) mail.delivery().sender()).getHost()).isEqualTo("another.example.test");
    Files.delete(keys);
    assertThatThrownBy(() -> service.updateWithSecrets(Map.of("mail.smtp.host", "failed.example.test"),
            Map.of("mail.smtp.password", "rejected-fixture"))).isInstanceOf(ProblemException.class);
    assertThat(service.getSettingValue("mail.smtp.host")).isEqualTo("another.example.test");
    assertThat(entities.findById(SettingEntity.class, "mail.smtp.host").getValue()).isEqualTo("another.example.test");
    assertThatThrownBy(mail::delivery).isInstanceOf(IllegalStateException.class).hasMessageContaining("密钥不可用");

    service.updateWithSecrets(Map.of("mail.smtp.host", ""), Collections.singletonMap("mail.smtp.password", null));
    assertThat(mail.delivery()).isNull();
    assertThat(entities.findById(SettingEntity.class, "mail.smtp.password").getValue()).isNull();
  }

  @Test
  void validatesDeclaredValueRulesWithoutReplacingExistingValues() {
    jdbc.update("insert into t_setting (name, value) values ('site.list.size', '0')");
    var service = startService();
    assertThat(service.getSettingValue("site.list.size")).isEqualTo("0");

    for (String invalid : List.of("0", "-1", "1.5", "2147483648")) {
      assertThatThrownBy(() -> service.update(Map.of("site.list.size", invalid)))
              .isInstanceOf(ProblemException.class);
    }
    assertThatThrownBy(() -> service.update(Map.of("comment.check", "yes"))).isInstanceOf(ProblemException.class);
    assertThatThrownBy(() -> service.update(Map.of("mail.smtp.security", "tls"))).isInstanceOf(ProblemException.class);
    assertThatThrownBy(() -> service.update(Map.of("maintenance.upgrade.note", "x".repeat(501))))
            .isInstanceOf(ProblemException.class);
    assertThat(service.getSettingsMap()).containsEntry("site.list.size", "0")
            .containsEntry("comment.check", "true").containsEntry("mail.smtp.security", "ssl");

    service.update(Map.of("site.list.size", "1", "mail.smtp.port", "65535", "maintenance.upgrade.note", "x".repeat(500)));
    assertThat(startService().getSettingsMap()).containsEntry("site.list.size", "1")
            .containsEntry("mail.smtp.port", "65535").containsEntry("maintenance.upgrade.note", "x".repeat(500));
  }

  @Test
  void servicePersistsUpdatesAndRejectsInvalidBatches() {
    var service = startService();
    var groups = service.settingGroups();
    assertThatThrownBy(groups::clear).isInstanceOf(UnsupportedOperationException.class);
    service.update(Map.of("site.locale", "en-US", "site.name", "我的博客"));
    assertThat(service.settingGroups()).isSameAs(groups);
    assertThat(service.publicSettings()).containsEntry("site.name", "我的博客");
    assertThat(service.publicSettings()).doesNotContainKey("auth.passkey.enabled");
    assertThatThrownBy(() -> service.update(Map.of("site.name", "invalid", "site.locale", "fr-FR")))
            .isInstanceOf(ProblemException.class);
    assertThat(service.getSettingsMap()).containsEntry("site.name", "我的博客");
    assertThat(entities.findById(SettingEntity.class, "site.name").getValue()).isEqualTo("我的博客");
    var restored = startService();
    assertThat(restored.getSettingsMap()).isEqualTo(service.getSettingsMap());
    assertThat(restored.settingGroups()).hasSize(7).allSatisfy(group -> {
      assertThat(group.name()).isNotBlank().isNotEqualTo(group.id());
      assertThat(group.description()).isNotBlank();
      assertThat(group.count()).isEqualTo((int) restored.searchSettings(null).stream()
              .filter(setting -> SettingDefinitions.settingGroup(setting.id()).equals(group.id())).count());
    });

    assertThat(restored.searchSettings("SITE.TIMEZONE")).extracting(SettingEntry::id).containsExactly("site.timezone");
  }

  @Test
  void keepsGroupDeclarationOrderWhenListingAndUpdatingSettings() {
    jdbc.update("insert into t_setting (name, value) values ('mail.zzz', 'old'), ('mail.aaa', 'old')");
    var service = startService();
    var mailKeys = List.of("mail.smtp.host", "mail.smtp.port", "mail.smtp.security", "mail.smtp.auth",
            "mail.smtp.username", "mail.smtp.password", "mail.from", "mail.smtp.connectiontimeout",
            "mail.smtp.writetimeout", "mail.smtp.timeout", "mail.enable");
    var smtpKeys = mailKeys.stream().filter(key -> key.startsWith("mail.smtp.")).toList();

    assertThat(service.listSettingsByGroup("mail")).extracting(SettingEntry::id).containsExactlyElementsOf(mailKeys);

    service.update(Map.of("mail.smtp.port", "587", "mail.aaa", "updated"));
    assertThat(service.getSettingValue("mail.aaa")).isEqualTo("updated");
    assertThat(service.listSettingsByGroup("mail")).extracting(SettingEntry::id).containsExactlyElementsOf(mailKeys);
    assertThat(service.searchSettings("SMTP")).extracting(SettingEntry::id)
            .containsExactlyElementsOf(smtpKeys.stream().sorted().toList());
  }

  private String keyFile;

  private SettingService startService() {
    BeanFactory beans = mock(BeanFactory.class);
    when(beans.getAnnotatedBeans(SettingBinding.class)).thenReturn(List.of());
    ConfigurableEnvironment environment = mock(ConfigurableEnvironment.class);
    when(environment.getProperty("settings.secret.key-file")).thenReturn(keyFile);
    ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    return new SettingService(beans, environment, publisher, entities, transactions,
            List.of(new MailSettingPolicy(), new SiteDisplaySettingPolicy()));
  }
}
