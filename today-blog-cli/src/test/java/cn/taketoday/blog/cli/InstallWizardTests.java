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

package cn.taketoday.blog.cli;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import java.sql.DriverManager;
import java.util.Map;
import java.util.UUID;

import infra.mariadb4j.DBConfigurationBuilder;
import infra.mariadb4j.MariaDB;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 安装向导输入边界测试。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/11/20
 */
class InstallWizardTests {

  @Test
  void acceptsAValidInstallationRequest() {
    InstallWizard.InstallationRequest request = InstallWizard.InstallationRequest.from(validForm());

    request.validate();

    assertThat(request.jdbcUrl()).isEqualTo(
            "jdbc:mysql://127.0.0.1:3306/today?useUnicode=true&characterEncoding=UTF-8&useSSL=false&serverTimezone=UTC");
    assertThat(request.serverName()).isEqualTo("blog.example.com");
  }

  @Test
  void acceptsSiteHostsWithoutTrailingSlashOrWithPort() {
    Map<String, String> form = validForm();
    form.put("siteHost", "https://blog.example.com");
    InstallWizard.InstallationRequest request = InstallWizard.InstallationRequest.from(form);

    request.validate();

    assertThat(request.serverName()).isEqualTo("blog.example.com");

    form.put("siteHost", "http://192.168.139.74:8080");
    InstallWizard.InstallationRequest withPort = InstallWizard.InstallationRequest.from(form);
    withPort.validate();

    assertThat(withPort.serverName()).isEqualTo("192.168.139.74");
  }

  @Test
  void rejectsNonEmptyValuesThatCouldEscapeGeneratedConfiguration() {
    Map<String, String> form = validForm();
    form.put("siteHost", "https://blog.example.com/\nproxy_pass http://evil");

    assertThatThrownBy(() -> InstallWizard.InstallationRequest.from(form).validate())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("站点地址必须是 http 或 https 地址");
  }

  @Test
  void rejectsWeakOrMismatchedAdministratorPasswords() {
    Map<String, String> form = validForm();
    form.put("bloggerPassword", "short");
    form.put("bloggerPasswordAgain", "different");

    assertThatThrownBy(() -> InstallWizard.InstallationRequest.from(form).validate())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("博主密码长度必须为 8 至 72 个字符");

    form.put("bloggerPassword", "long-enough-password");
    assertThatThrownBy(() -> InstallWizard.InstallationRequest.from(form).validate())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("两次输入的博主密码不一致");
  }

  @Test
  void migratesAnEmptyDatabaseBeforeSavingSiteSettings() throws Exception {
    var database = MariaDB.newEmbeddedDB(DBConfigurationBuilder.newBuilder().setPort(0)
            .setSocket("/tmp/blog-install-" + UUID.randomUUID() + ".sock").build());
    try {
      database.start();
      database.createDB("install_wizard_test");
      var form = validForm();
      form.put("databasePort", Integer.toString(database.getConfiguration().getPort()));
      form.put("databaseName", "install_wizard_test");
      form.put("databaseUser", "root");
      form.put("databasePassword", "");
      form.put("siteName", "新站点");
      var request = InstallWizard.InstallationRequest.from(form);
      var installer = new InstallWizard.DatabaseInstaller(request);
      installer.initialize();

      try (var connection = DriverManager.getConnection(request.jdbcUrl(), request.databaseUser(), request.databasePassword());
              var statement = connection.createStatement();
              var settings = statement.executeQuery("select name, value from t_setting where name in ('site.name', 'site.host') order by name")) {
        assertThat(settings.next()).isTrue();
        assertThat(settings.getString("name")).isEqualTo("site.host");
        assertThat(settings.getString("value")).isEqualTo(request.siteHost());
        assertThat(settings.next()).isTrue();
        assertThat(settings.getString("name")).isEqualTo("site.name");
        assertThat(settings.getString("value")).isEqualTo("新站点");
      }
      assertThatThrownBy(installer::initialize).isInstanceOf(IllegalStateException.class).hasMessageContaining("不是空库");
    }
    finally {
      database.stop();
    }
  }

  @Test
  void upgradingRevokesLegacyUserKeysBeforeRemovingTheirOwner() throws Exception {
    var database = MariaDB.newEmbeddedDB(DBConfigurationBuilder.newBuilder().setPort(0)
            .setSocket("/tmp/blog-keys-" + UUID.randomUUID() + ".sock").build());
    try {
      database.start();
      database.createDB("legacy_keys_test");
      String url = "jdbc:mysql://127.0.0.1:" + database.getConfiguration().getPort() + "/legacy_keys_test";
      var flyway = Flyway.configure().dataSource(url, "root", "")
              .locations("classpath:db/migration").sqlMigrationPrefix("v");
      flyway.target("3.5").load().migrate();

      try (var connection = DriverManager.getConnection(url, "root", ""); var statement = connection.createStatement()) {
        statement.executeUpdate("insert into blogger (email) values ('admin@example.test')");
        statement.executeUpdate("insert into `user` (id, email) values (10, 'admin@example.test'), (11, 'reader@example.test')");
        statement.executeUpdate("""
                insert into t_api_key (user_id, name, key_hash)
                values (10, 'Old admin key', repeat('a', 64)), (11, 'Reader key', repeat('b', 64))
                """);
         flyway.target("4.1").load().migrate();

         try (var keys = statement.executeQuery("select count(*) from t_api_key where revoked_at is not null and scopes = ''")) {
          assertThat(keys.next()).isTrue();
          assertThat(keys.getInt(1)).isEqualTo(2);
        }
        try (var columns = statement.executeQuery("""
                select count(*) from information_schema.columns
                where table_schema = database() and table_name in ('t_api_key', 't_passkey')
                and column_name in ('user_id', 'blogger_id')
                """)) {
          assertThat(columns.next()).isTrue();
          assertThat(columns.getInt(1)).isZero();
        }
      }
    }
    finally {
      database.stop();
    }
  }

  @Test
  void settingsMigrationBlocksNewlyPublicValuesAndPreservesAllStoredValues() throws Exception {
    var database = MariaDB.newEmbeddedDB(DBConfigurationBuilder.newBuilder().setPort(0)
            .setSocket("/tmp/blog-setting-migration-" + UUID.randomUUID() + ".sock").build());
    try {
      database.start();
      database.createDB("legacy_settings_test");
      String url = "jdbc:mysql://127.0.0.1:" + database.getConfiguration().getPort() + "/legacy_settings_test";
      var migrations = Flyway.configure().dataSource(url, "root", "")
              .locations("classpath:db/migration").sqlMigrationPrefix("v");
      migrations.target("4.1").load().migrate();
      try (var connection = DriverManager.getConnection(url, "root", ""); var statement = connection.createStatement()) {
        statement.executeUpdate("update t_setting set `public` = false, value = 'private' where name = 'site.name'");
        statement.executeUpdate("insert into t_setting (name, value, `public`) values ('legacy.custom', '', false)");
        var upgrade = migrations.target("4.2").load();
        assertThatThrownBy(upgrade::migrate).hasMessageContaining("legacy_private_setting_would_be_public");
        try (var saved = statement.executeQuery("select value, `public` from t_setting where name = 'site.name'")) {
          assertThat(saved.next()).isTrue();
          assertThat(saved.getString("value")).isEqualTo("private");
          assertThat(saved.getBoolean("public")).isFalse();
        }

        statement.executeUpdate("update t_setting set `public` = true where name = 'site.name'");
        upgrade.repair();
        upgrade.migrate();
        try (var saved = statement.executeQuery("select * from t_setting where name in ('legacy.custom', 'site.name') order by name")) {
          assertThat(saved.getMetaData().getColumnCount()).isEqualTo(2);
          assertThat(saved.next()).isTrue();
          assertThat(saved.getString("name")).isEqualTo("legacy.custom");
          assertThat(saved.getString("value")).isEmpty();
          assertThat(saved.next()).isTrue();
          assertThat(saved.getString("name")).isEqualTo("site.name");
          assertThat(saved.getString("value")).isEqualTo("private");
        }
      }
    }
    finally {
      database.stop();
    }
  }

  private Map<String, String> validForm() {
    return new java.util.HashMap<>(Map.ofEntries(
            Map.entry("serviceManager", "direct"),
            Map.entry("databaseHost", "127.0.0.1"),
            Map.entry("databasePort", "3306"),
            Map.entry("databaseName", "today"),
            Map.entry("databaseUser", "today"),
            Map.entry("databasePassword", "database-password"),
            Map.entry("siteName", "TODAY BLOG"),
            Map.entry("siteHost", "https://blog.example.com/"),
            Map.entry("bloggerName", "管理员"),
            Map.entry("bloggerEmail", "admin@example.com"),
            Map.entry("bloggerPassword", "strong-password"),
            Map.entry("bloggerPasswordAgain", "strong-password")));
  }

}
