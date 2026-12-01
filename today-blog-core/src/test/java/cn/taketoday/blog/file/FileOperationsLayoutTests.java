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

package cn.taketoday.blog.file;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;
import java.util.Map;

import cn.taketoday.blog.file.FileOperations.Layout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 验证公共文件目录布局。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/11/22
 */
class FileOperationsLayoutTests {

  @Test
  void usesTheSuppliedDefaultWhenTheEnvironmentRootIsMissingOrBlank() {
    Path defaultRoot = Path.of("/srv/development-blog");

    assertThat(Layout.fromEnvironment(Map.of(), defaultRoot).data())
            .isEqualTo(defaultRoot.resolve("data"));
    assertThat(Layout.fromEnvironment(Map.of(Layout.ROOT_ENVIRONMENT, "  "), defaultRoot).data())
            .isEqualTo(defaultRoot.resolve("data"));
  }

  @Test
  void normalizesTheEnvironmentRootInsteadOfUsingTheSuppliedDefault() {
    Layout layout = Layout.fromEnvironment(
            Map.of(Layout.ROOT_ENVIRONMENT, "  /srv/old/../blog  "), Path.of("/srv/development-blog"));

    assertThat(layout.data()).isEqualTo(Path.of("/srv/blog/data"));
  }

  @Test
  void defaultsToSharedDataRoot() {
    Layout layout = Layout.fromEnvironment(Map.of());
    assertThat(layout.root()).isEqualTo(Path.of("/var/lib/today-blog"));
    assertThat(layout.data()).isEqualTo(Path.of("/var/lib/today-blog/data"));
    assertThat(layout.uploads()).isEqualTo(Path.of("/var/lib/today-blog/data/upload"));
    assertThat(layout.backups()).isEqualTo(Path.of("/var/lib/today-blog/backups/db"));
    assertThat(layout.upgrade()).isEqualTo(Path.of("/var/lib/today-blog/upgrade"));
    assertThat(layout.packages()).isEqualTo(Path.of("/var/lib/today-blog/upgrade/packages"));
    assertThat(layout.logs()).isEqualTo(Path.of("/var/lib/today-blog/logs"));
    assertThat(layout.tmp()).isEqualTo(Path.of("/var/lib/today-blog/tmp"));
  }

  @Test
  void readsEnvironmentOverride() {
    Layout layout = Layout.fromEnvironment(Map.of(Layout.ROOT_ENVIRONMENT, "/srv/blog/"));
    assertThat(layout.root()).isEqualTo(Path.of("/srv/blog"));
    assertThat(layout.backups()).isEqualTo(Path.of("/srv/blog/backups/db"));
    assertThat(layout.uploads()).isEqualTo(Path.of("/srv/blog/data/upload"));
  }

  @Test
  void preservesExplicitAttachmentDirectory() {
    Layout layout = Layout.fromEnvironment(Map.of(Layout.ROOT_ENVIRONMENT, "/srv/blog", "TODAY_BLOG_DATA", "/srv/attachments"));
    assertThat(layout.uploads()).isEqualTo(Path.of("/srv/attachments/upload"));
    assertThat(layout.backups()).isEqualTo(Path.of("/srv/blog/backups/db"));
  }

  @Test
  void rejectsRelativeRoot() {
    assertThatThrownBy(() -> new Layout(Path.of("relative")))
            .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> Layout.fromEnvironment(Map.of(Layout.ROOT_ENVIRONMENT, "relative")))
            .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void exposesRelativePaths() {
    Layout layout = new Layout(Path.of("/srv/blog"));
    assertThat(layout.relative(Path.of("/srv/blog/backups/db/1"))).isEqualTo("backups/db/1");
    assertThat(layout.relative(Path.of("/srv/blog"))).isEqualTo(".");
  }

  @Test
  void storedPackagePathResolvesUnderTheCurrentDataRoot() {
    Layout original = new Layout(Path.of("/srv/blog"));
    Layout relocated = new Layout(Path.of("/srv/new-blog"));
    String stored = StoredPath.relativize(original.packages(), original.packages().resolve("123/package.zip"));

    assertThat(stored).isEqualTo("123/package.zip");
    assertThat(relocated.resolvePackage(stored)).isEqualTo(relocated.packages().resolve("123/package.zip"));
  }

  @ParameterizedTest
  @ValueSource(strings = { "", "/srv/blog/upgrade/packages/123/package.zip", "C:/123/package.zip",
          "../package.zip", "123/../package.zip", "123//package.zip", "123/other.zip", "package.zip" })
  void rejectsInvalidStoredPackagePaths(String location) {
    Layout layout = new Layout(Path.of("/srv/blog"));
    assertThatThrownBy(() -> layout.resolvePackage(location)).isInstanceOf(IllegalArgumentException.class);
  }

}
