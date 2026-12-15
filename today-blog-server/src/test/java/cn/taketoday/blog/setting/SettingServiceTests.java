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

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import cn.taketoday.blog.problem.ProblemException;
import cn.taketoday.blog.web.Pageable;
import infra.beans.factory.BeanFactory;
import infra.context.ApplicationEventPublisher;
import infra.core.env.ConfigurableEnvironment;
import infra.core.env.PropertySources;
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
                name varchar(255) not null primary key,
                value text,
                `public` bit not null default true,
                description text,
                value_type varchar(255) not null default 'string',
                update_at datetime on update current_timestamp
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
  void startupInsertsMissingDefaultsAndOnlyRefreshesExistingMetadata() {
    jdbc.update("""
            insert into t_setting (name, value, `public`, description, update_at)
            values ('comment.check', 'false', false, '旧描述', '2026-12-08 00:00:00'),
                   ('site.locale', 'en-US', true, '旧语言描述', null),
                   ('legacy', '保留', false, '旧配置', null)
            """);
    Instant originalTimestamp = entities.findById(Setting.class, "comment.check").getUpdateAt();

    var service = startService();
    assertThat(service.getSettingsMap()).containsEntry("site.locale", "en-US")
            .containsEntry("maintenance.upgrade.backupTimeoutSeconds", "600")
            .containsEntry("legacy", "保留")
            .doesNotContainKey("site._description");
    assertThat(entities.findById(Setting.class, "site.locale").getDescription()).isEqualTo("站点默认语言（zh-CN 或 en-US）");
    assertThat(entities.findById(Setting.class, "site.timezone").getValue()).isEqualTo("Asia/Shanghai");
    assertThat(entities.findById(Setting.class, "maintenance.upgrade.backupEnabled").getOpen()).isFalse();
    var saved = entities.findById(Setting.class, "comment.check");
    assertThat(saved.getValue()).isEqualTo("false");
    assertThat(saved.getOpen()).isFalse();
    assertThat(saved.getUpdateAt()).isNotNull().isEqualTo(originalTimestamp);
    assertThat(saved.getDescription()).isNull();
    assertThat(saved.getValueType()).isEqualTo(SettingValueType.bool);
    assertThat(service.publicSettings()).doesNotContainKey("comment.check");
    assertThat(service.settingGroups()).contains(new SettingGroup(".", 1, ".", ""));
    assertThat(startService().getSettingsMap()).isEqualTo(service.getSettingsMap());
  }

  @Test
  void initializesFrontendCachePresetsAsAPrivateSetting() {
    var service = startService();
    assertThat(service.getSettingValue("frontend.cache.presets")).isEqualTo("{}");
    assertThat(service.publicSettings()).doesNotContainKey("frontend.cache.presets");

    service.update(Map.of("frontend.cache.presets", "{\"upload\":\"1h\"}"));
    assertThat(startService().getSettingValue("frontend.cache.presets")).isEqualTo("{\"upload\":\"1h\"}");
  }

  @Test
  void persistsPrivateSmtpSettingsAndUsesUpdatesForNextDelivery() {
    var service = startService();
    var mail = new MailSettings(service);
    assertThat(mail.delivery()).isNull();

    service.update(Map.of("mail.smtp.host", "smtp.example.test", "mail.smtp.port", "587",
            "mail.smtp.security", "starttls", "mail.smtp.username", "blog@example.test",
            "mail.smtp.password", "test-app-password"));
    var delivery = mail.delivery();
    var sender = (JavaMailSenderImpl) delivery.sender();
    assertThat(sender.getHost()).isEqualTo("smtp.example.test");
    assertThat(sender.getPort()).isEqualTo(587);
    assertThat(sender.getUsername()).isEqualTo("blog@example.test");
    assertThat(sender.getPassword()).isEqualTo("test-app-password");
    assertThat(sender.getJavaMailProperties()).containsEntry("mail.smtp.starttls.required", "true");
    assertThat(delivery.from()).isEqualTo("blog@example.test");

    var publish = new Setting("mail.smtp.password", null);
    publish.setOpen(true);
    assertThatThrownBy(() -> service.update(publish)).isInstanceOf(ProblemException.class);
    assertThatThrownBy(() -> service.update(Map.of("mail.smtp.port", "65536"))).isInstanceOf(ProblemException.class);

    service.update(Map.of("mail.smtp.from", "notify@example.test", "mail.smtp.password", "new-app-password"));
    assertThat(mail.delivery().from()).isEqualTo("notify@example.test");
    assertThat(((JavaMailSenderImpl) mail.delivery().sender()).getPassword()).isEqualTo("new-app-password");

    var restored = startService();
    assertThat(restored.getSettingsMap()).doesNotContainKey("mail.smtp.password");
    assertThat(restored.publicSettings()).doesNotContainKeys("mail.smtp.host", "mail.smtp.username", "mail.smtp.password");
    assertThat(restored.settings()).filteredOn(setting -> "mail.smtp.password".equals(setting.getName()))
            .singleElement().satisfies(setting -> {
              assertThat(setting.getOpen()).isFalse();
              assertThat(setting.getValue()).isEmpty();
            });
    assertThat(((JavaMailSenderImpl) new MailSettings(restored).delivery().sender()).getPassword())
            .isEqualTo("new-app-password");

    service.update(Map.of("mail.smtp.host", ""));
    assertThat(mail.delivery()).isNull();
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
    assertThatThrownBy(() -> service.update(List.of(new Setting("site.name", "invalid"),
            new Setting("site.locale", "fr-FR")))).isInstanceOf(ProblemException.class);
    assertThat(service.getSettingsMap()).containsEntry("site.name", "我的博客");
    assertThat(entities.findById(Setting.class, "site.name").getValue()).isEqualTo("我的博客");
    var restored = startService();
    assertThat(restored.getSettingsMap()).isEqualTo(service.getSettingsMap());
    assertThat(restored.settingGroups()).hasSize(7).allSatisfy(group -> {
      assertThat(group.name()).isNotBlank().isNotEqualTo(group.group());
      assertThat(group.description()).isNotBlank();
      assertThat(group.count()).isEqualTo((int) restored.settings().stream()
              .filter(setting -> SettingService.settingGroup(setting.getName()).equals(group.group())).count());
    });

    Pageable pageable = mock(Pageable.class);
    when(pageable.pageNumber()).thenReturn(1);
    when(pageable.pageSize()).thenReturn(1);
    var page = restored.querySettings("TIMEZONE", "site", pageable);
    assertThat(page.getTotal()).isEqualTo(1);
    assertThat(page.getData()).extracting(Setting::getName).containsExactly("site.timezone");
    assertThat(restored.querySettings("TIMEZONE", "comment", pageable).getTotal()).isZero();
    when(pageable.pageNumber()).thenReturn(Integer.MAX_VALUE);
    assertThat(restored.querySettings(null, "site", pageable).getData()).isEmpty();
  }

  private SettingService startService() {
    BeanFactory beans = mock(BeanFactory.class);
    when(beans.getAnnotatedBeans(SettingBinding.class)).thenReturn(List.of());
    ConfigurableEnvironment environment = mock(ConfigurableEnvironment.class);
    when(environment.getPropertySources()).thenReturn(mock(PropertySources.class));
    ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    return new SettingService(beans, environment, publisher, entities, transactions);
  }
}
