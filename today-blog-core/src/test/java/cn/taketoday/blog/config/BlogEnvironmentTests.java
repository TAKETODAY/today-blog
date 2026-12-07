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

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * 验证 Server 和 CLI 共用的进程环境配置。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/07
 */
class BlogEnvironmentTests {

  @Test
  void usesNewNamesBeforeLegacyNamesAndDefaults() {
    var environment = new BlogEnvironment(Map.of(
            "TODAY_BLOG_UPGRADE_CONFIG_FILE", "/srv/blog/upgrade.properties",
            "BLOG_UPGRADE_CONFIG", "/legacy/upgrade.properties",
            "TODAY_BLOG_RELEASE_MAPPING_ROOTS_FILE", " ",
            "BLOG_MAPPING_ROOTS", "/legacy/mapping-roots",
            "BLOG_RELEASE_PATH", "/srv/blog/releases/1"));

    assertThat(environment.upgradeConfigFile()).isEqualTo(Path.of("/srv/blog/upgrade.properties"));
    assertThat(environment.releaseMappingRootsFile()).isEqualTo(Path.of("/legacy/mapping-roots"));
    assertThat(environment.releaseDir()).isEqualTo(Path.of("/srv/blog/releases/1"));
    assertThat(environment.dataPolicyFile()).isEqualTo(Path.of("/etc/today-blog/data.properties"));
  }

  @Test
  void resolvesRuntimeDirectoryWithoutAcceptingAmbiguousLegacyNames() {
    var environment = new BlogEnvironment(Map.of("TODAY_BLOG_DATA", "/legacy/data", "BLOG_DATA_ROOT", "/legacy"));
    assertThat(environment.runtimeDir()).isEqualTo(Path.of("/var/lib/today-blog"));
    assertThat(environment.releaseDir()).isNull();

    var configured = new BlogEnvironment(Map.of(BlogEnvironment.RUNTIME_DIR, "/srv/blog/../runtime"));
    assertThat(configured.runtimeDir()).isEqualTo(Path.of("/srv/runtime"));

    var invalid = new BlogEnvironment(Map.of(BlogEnvironment.RUNTIME_DIR, "relative/path"));
    assertThatIllegalArgumentException().isThrownBy(invalid::runtimeDir).withMessageContaining(BlogEnvironment.RUNTIME_DIR);
  }

  @Test
  void resolvesTypedServiceSettings() {
    var defaults = new BlogEnvironment(Map.of());
    assertThat(defaults.serviceManager()).isEqualTo(BlogEnvironment.ServiceManager.DIRECT);
    assertThat(defaults.healthUrl()).isEqualTo(URI.create("http://127.0.0.1:8080/api/internal/health"));

    var legacy = new BlogEnvironment(Map.of("BLOG_SERVICE_MANAGER", "systemd"));
    assertThat(legacy.serviceManager()).isEqualTo(BlogEnvironment.ServiceManager.SYSTEMD);

    var invalid = new BlogEnvironment(Map.of("TODAY_BLOG_SERVICE_MANAGER", "invalid", "BLOG_SERVICE_MANAGER", "systemd"));
    assertThatIllegalArgumentException().isThrownBy(invalid::serviceManager).withMessageContaining("TODAY_BLOG_SERVICE_MANAGER");
  }

}
