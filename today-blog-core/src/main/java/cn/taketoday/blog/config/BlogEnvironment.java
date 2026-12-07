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

package cn.taketoday.blog.config;

import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.Function;

/**
 * Server 和 CLI 共用的进程环境配置。目录布局和文件权限校验由使用方负责。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/07
 */
public final class BlogEnvironment {

  public static final String RUNTIME_DIR = "TODAY_BLOG_RUNTIME_DIR";
  public static final String INSTALL_DIR = "TODAY_BLOG_INSTALL_DIR";
  public static final String RELEASE_DIR = "TODAY_BLOG_RELEASE_DIR";

  public static final Path DEFAULT_UPGRADE_CONFIG_FILE = Path.of("/etc/today-blog/upgrade.properties");
  public static final Path DEFAULT_DATA_POLICY_FILE = Path.of("/etc/today-blog/data.properties");
  public static final Path DEFAULT_RELEASE_MAPPING_ROOTS_FILE = Path.of("/etc/today-blog/release-mapping-roots");

  private static final BlogEnvironment SYSTEM = new BlogEnvironment(System::getenv);

  private final Function<String, @Nullable String> environment;

  public BlogEnvironment(Map<String, String> environment) {
    this(Map.copyOf(environment)::get);
  }

  private BlogEnvironment(Function<String, @Nullable String> environment) {
    this.environment = environment;
  }

  public static BlogEnvironment system() {
    return SYSTEM;
  }

  public Path runtimeDir() {
    Path root = Path.of(valueOrDefault(RUNTIME_DIR, null, "/var/lib/today-blog"));
    if (!root.isAbsolute()) {
      throw new IllegalArgumentException(RUNTIME_DIR + " 必须是绝对路径");
    }
    return root.normalize();
  }

  public Path installDir() {
    return Path.of(valueOrDefault(INSTALL_DIR, "BLOG_INSTALL_PATH", "/opt/today-blog"));
  }

  public @Nullable Path releaseDir() {
    String directory = value(RELEASE_DIR, "BLOG_RELEASE_PATH");
    return directory == null ? null : Path.of(directory);
  }

  public Path installerConfigDir() {
    return Path.of(valueOrDefault("TODAY_BLOG_INSTALLER_CONFIG_DIR", "BLOG_CONFIG_DIRECTORY", "/etc/today-blog"))
            .toAbsolutePath().normalize();
  }

  public Path upgradeConfigFile() {
    return path("TODAY_BLOG_UPGRADE_CONFIG_FILE", "BLOG_UPGRADE_CONFIG", DEFAULT_UPGRADE_CONFIG_FILE);
  }

  public Path siteBackupConfigFile() {
    return Path.of(valueOrDefault("TODAY_BLOG_SITE_BACKUP_CONFIG_FILE", "BLOG_SITE_BACKUP_CONFIG",
            "/etc/today-blog/site-backup.properties"));
  }

  public Path dataPolicyFile() {
    return path("TODAY_BLOG_DATA_POLICY_FILE", "BLOG_DATA_POLICY", DEFAULT_DATA_POLICY_FILE);
  }

  public Path releaseMappingRootsFile() {
    return path("TODAY_BLOG_RELEASE_MAPPING_ROOTS_FILE", "BLOG_MAPPING_ROOTS", DEFAULT_RELEASE_MAPPING_ROOTS_FILE);
  }

  public URI healthUrl() {
    return URI.create(valueOrDefault("TODAY_BLOG_HEALTH_URL", "BLOG_HEALTH_URL", "http://127.0.0.1:8080/api/internal/health"));
  }

  public ServiceManager serviceManager() {
    String mode = valueOrDefault("TODAY_BLOG_SERVICE_MANAGER", "BLOG_SERVICE_MANAGER", "direct");
    return switch (mode) {
      case "direct" -> ServiceManager.DIRECT;
      case "systemd" -> ServiceManager.SYSTEMD;
      default -> throw new IllegalArgumentException("TODAY_BLOG_SERVICE_MANAGER 必须为 direct 或 systemd");
    };
  }

  public Path apiLauncherExecutable() {
    return Path.of(valueOrDefault("TODAY_BLOG_API_LAUNCHER_EXECUTABLE", "BLOG_API_LAUNCHER",
            "/usr/local/lib/today-blog/launch-api"));
  }

  public Path updaterExecutable() {
    return Path.of(valueOrDefault("TODAY_BLOG_UPDATER_EXECUTABLE", "BLOG_UPDATER_COMMAND",
            "/usr/local/lib/today-blog/today-updater"));
  }

  private Path path(String name, String alias, Path fallback) {
    String configured = value(name, alias);
    return configured == null ? fallback : Path.of(configured);
  }

  private String valueOrDefault(String name, @Nullable String alias, String fallback) {
    String configured = value(name, alias);
    return configured == null ? fallback : configured;
  }

  private @Nullable String value(String name, @Nullable String alias) {
    String configured = environment.apply(name);
    if (configured != null && !configured.isBlank()) {
      return configured;
    }
    String legacy = alias == null ? null : environment.apply(alias);
    return legacy == null || legacy.isBlank() ? null : legacy;
  }

  public enum ServiceManager {
    DIRECT, SYSTEMD
  }

}
