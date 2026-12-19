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

import java.io.IOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Map;
import java.util.TreeMap;

import cn.taketoday.blog.config.BlogEnvironment;
import cn.taketoday.blog.setting.SecretSettingsCipher;
import cn.taketoday.blog.updater.UpgradeFiles;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * 停写窗口内在单个事务中迁移、轮换或核验敏感设置。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/17
 */
final class SecretSettingsCommand {

  private static final String DEFINITIONS = "META-INF/today-blog/settings.json";

  enum Operation {
    MIGRATE, ROTATE, VERIFY
  }

  static void run(UpgradeFiles files, Operation operation) throws Exception {
    SecretSettingsCipher cipher = SecretSettingsCipher.load(SecretSettingsCipher.configuredKeyFile());
    var database = UpgradeDatabase.read(BlogEnvironment.system().upgradeConfigFile(), files);
    Map<String, String> names = secretNames();
    Class.forName("com.mysql.cj.jdbc.Driver");
    try (var connection = DriverManager.getConnection(database.url(), database.user(), database.password())) {
      int changed = execute(connection, names, cipher, operation);
      System.out.println("敏感设置操作完成，更新数量: " + changed);
    }
    catch (SQLException ex) {
      throw new IOException("敏感设置数据库操作失败，请检查连接配置、数据库权限和事务状态");
    }
  }

  static Map<String, String> secretNames() throws IOException {
    var names = new TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER);
    var declared = new TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER);
    var mapper = JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();
    var resources = SecretSettingsCommand.class.getClassLoader().getResources(DEFINITIONS);
    while (resources.hasMoreElements()) {
      try (var input = resources.nextElement().openStream()) {
        var root = mapper.readTree(input);
        for (var group : root.properties()) {
          String groupId = group.getKey();
          if (groupId.equals("$schema")) {
            continue;
          }
          var entries = group.getValue().path("entries");
          if (!entries.isArray()) {
            throw new IOException("设置分组的 entries 必须为数组: " + groupId);
          }
          for (var item : entries) {
            var id = item.path("id");
            if (!id.isString() || id.asString().isBlank()) {
              throw new IOException("设置项标识无效: " + groupId);
            }
            String name = id.asString();
            int separator = name.indexOf('.');
            String namespace = separator > 0 ? name.substring(0, separator) : ".";
            if (!groupId.equals(namespace)) {
              throw new IOException("设置项标识与分组不匹配: " + name + " / " + groupId);
            }
            if (declared.putIfAbsent(name, name) != null) {
              throw new IOException("设置定义存在重复键");
            }
            if (item.path("secret").asBoolean()) {
              names.put(name, name);
            }
          }
        }
      }
    }
    if (names.isEmpty()) {
      throw new IOException("找不到敏感设置定义");
    }
    return names;
  }

  static int execute(Connection connection, Map<String, String> names, SecretSettingsCipher cipher, Operation operation)
          throws SQLException {
    connection.setAutoCommit(false);
    try {
      var seen = new HashSet<String>();
      var changes = new TreeMap<String, String>();
      try (var query = connection.prepareStatement("SELECT name, value FROM t_setting FOR UPDATE");
              var rows = query.executeQuery()) {
        while (rows.next()) {
          String rowName = rows.getString(1);
          String name = names.get(rowName);
          if (name == null) {
            continue;
          }
          if (!seen.add(name)) {
            throw new IllegalStateException("敏感设置存在多个大小写变体: " + name);
          }
          String stored = rows.getString(2);
          if (stored == null || stored.isEmpty()) {
            continue;
          }
          if (SecretSettingsCipher.hasEnvelope(stored)) {
            if (operation == Operation.ROTATE) {
              String rotated = cipher.rotate(name, stored);
              if (!rotated.equals(stored)) {
                changes.put(rowName, rotated);
              }
            }
            else {
              cipher.decrypt(name, stored);
            }
          }
          else if (operation == Operation.MIGRATE) {
            changes.put(rowName, cipher.encrypt(name, stored));
          }
          else {
            throw new IllegalStateException("存在尚未迁移的敏感设置: " + name);
          }
        }
      }
      if (!changes.isEmpty()) {
        try (var update = connection.prepareStatement("UPDATE t_setting SET value = ? WHERE name = ?")) {
          for (var entry : changes.entrySet()) {
            update.setString(1, entry.getValue());
            update.setString(2, entry.getKey());
            if (update.executeUpdate() != 1) {
              throw new SQLException("敏感设置未更新");
            }
          }
        }
      }
      connection.commit();
      return changes.size();
    }
    catch (SQLException | RuntimeException ex) {
      connection.rollback();
      throw ex;
    }
  }
}
