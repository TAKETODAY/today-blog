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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Base64;
import java.util.UUID;

import cn.taketoday.blog.setting.SecretSettingsCipher;
import infra.mariadb4j.DBConfigurationBuilder;
import infra.mariadb4j.MariaDB;

import static cn.taketoday.blog.cli.SecretSettingsCommand.Operation.MIGRATE;
import static cn.taketoday.blog.cli.SecretSettingsCommand.Operation.ROTATE;
import static cn.taketoday.blog.cli.SecretSettingsCommand.Operation.VERIFY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/17
 */
class SecretSettingsCommandTests {

  private static final String NAME = "mail.smtp.password";

  @TempDir
  Path temp;

  @Test
  void migratesVerifiesAndRotatesWhileRetainingTheAbilityToRestoreAnOldValue() throws Exception {
    var database = MariaDB.newEmbeddedDB(DBConfigurationBuilder.newBuilder().setPort(0)
            .setSocket("/tmp/blog-secret-settings-" + UUID.randomUUID() + ".sock").build());
    try {
      database.start();
      database.createDB("secret_settings_test");
      String url = "jdbc:mysql://127.0.0.1:" + database.getConfiguration().getPort() + "/secret_settings_test";
      try (var connection = DriverManager.getConnection(url, "root", ""); var sql = connection.createStatement()) {
        sql.executeUpdate("CREATE TABLE t_setting (name VARCHAR(255) PRIMARY KEY, value TEXT) ENGINE=InnoDB");
        sql.executeUpdate("INSERT INTO t_setting VALUES ('MAIL.SMTP.PASSWORD', 'test value'), ('mail.smtp.host', 'smtp.example.test')");
        var names = SecretSettingsCommand.secretNames();
        var original = cipher("old", true);
        assertThat(SecretSettingsCommand.execute(connection, names, original, MIGRATE)).isEqualTo(1);
        String backup = read(connection, "MAIL.SMTP.PASSWORD");
        assertThat(backup).startsWith("enc:v1:old:").doesNotContain("test value");
        assertThat(original.decrypt(NAME, backup)).isEqualTo("test value");
        assertThat(SecretSettingsCommand.execute(connection, names, original, MIGRATE)).isZero();
        assertThat(read(connection, "mail.smtp.host")).isEqualTo("smtp.example.test");

        var rotated = cipher("new", true);
        assertThat(SecretSettingsCommand.execute(connection, names, rotated, ROTATE)).isEqualTo(1);
        String stored = read(connection, "MAIL.SMTP.PASSWORD");
        assertThat(stored).startsWith("enc:v1:new:").isNotEqualTo(backup);
        assertThat(SecretSettingsCommand.execute(connection, names, cipher("new", false), VERIFY)).isZero();
        assertThat(rotated.decrypt(NAME, backup)).isEqualTo("test value");
        assertThatThrownBy(() -> rotated.decrypt("different.key", backup)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cipher("new", false).decrypt(NAME, backup)).isInstanceOf(IllegalStateException.class);
        assertThat(original.encrypt(NAME, "test value")).isNotEqualTo(backup);

        try (var update = connection.prepareStatement("UPDATE t_setting SET value = ? WHERE name = 'MAIL.SMTP.PASSWORD'")) {
          String corrupt = stored.substring(0, 11) + (stored.charAt(11) == 'A' ? 'B' : 'A') + stored.substring(12);
          update.setString(1, corrupt);
          update.executeUpdate();
          connection.commit();
          assertThatThrownBy(() -> SecretSettingsCommand.execute(connection, names, rotated, MIGRATE))
                  .isInstanceOf(IllegalStateException.class);
          assertThat(read(connection, "MAIL.SMTP.PASSWORD")).isEqualTo(corrupt);
        }
      }
    }
    finally {
      database.stop();
    }
  }

  private SecretSettingsCipher cipher(String active, boolean keepOld) throws Exception {
    Path file = temp.toRealPath().resolve(active + (keepOld ? "-full" : "-only"));
    if (!Files.exists(file)) {
      Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
      byte[] oldKey = new byte[32];
      byte[] newKey = new byte[32];
      newKey[0] = 1;
      var encoder = Base64.getUrlEncoder().withoutPadding();
      Files.writeString(file, "active=" + active + "\nkey.new=" + encoder.encodeToString(newKey) + '\n'
              + (keepOld ? "key.old=" + encoder.encodeToString(oldKey) + '\n' : ""));
    }
    return SecretSettingsCipher.load(file);
  }

  private static String read(Connection connection, String name) throws SQLException {
    try (var select = connection.prepareStatement("SELECT value FROM t_setting WHERE name = ?")) {
      select.setString(1, name);
      try (var result = select.executeQuery()) {
        assertThat(result.next()).isTrue();
        return result.getString(1);
      }
    }
  }
}
