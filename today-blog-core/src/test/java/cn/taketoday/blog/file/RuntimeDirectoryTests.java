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

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.UUID;

import infra.util.FileSystemUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 验证静态目录工厂和共享目录。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/11/22
 */
class RuntimeDirectoryTests {

  @Test
  void createsDirectoryUnderTheConfiguredDataPath() {
    String name = "file-operations-test-" + UUID.randomUUID();
    RuntimeDirectory directory = RuntimeDirectory.forDirectory(name);
    try {
      Path expected = Path.of(System.getenv("TODAY_BLOG_RUNTIME_DIR"), name);
      assertThat(directory.getPath()).isEqualTo(expected).isDirectory();
      assertThat(directory.getPath("image/photo.png")).isEqualTo(expected.resolve("image/photo.png"));
    }
    finally {
      FileSystemUtils.deleteRecursively(directory.getFile());
    }
  }

  @Test
  void preparesApplicationDirectoriesTogether() {
    RuntimeDirectory.initializeApplicationDirectories();

    Path root = Path.of(System.getenv("TODAY_BLOG_RUNTIME_DIR"));
    assertThat(RuntimeDirectory.attachments.getPath()).isEqualTo(root.resolve("data/upload")).isDirectory();
    assertThat(RuntimeDirectory.multipart.getPath()).isEqualTo(root.resolve("tmp/multipart")).isDirectory();
    assertThat(RuntimeDirectory.tempFiles.getPath()).isEqualTo(root.resolve("tmp/files")).isDirectory();
  }

  @Test
  void createsMissingDirectoriesWhenPersisting() {
    RuntimeDirectory workspace = RuntimeDirectory.forDirectory("file-operations-test-" + UUID.randomUUID());
    try {
      RuntimeDirectory directory = workspace.subdirectory("uploads");
      assertThat(directory.getPath()).doesNotExist();

      var result = directory.persistOutputStream("image/photo.txt", output -> output.write("photo".getBytes(StandardCharsets.UTF_8)));

      assertThat(result.isSuccess()).isTrue();
      assertThat(directory.getPath("image/photo.txt")).hasContent("photo");
    }
    finally {
      FileSystemUtils.deleteRecursively(workspace.getFile());
    }
  }

  @Test
  void rejectsPathsOutsideTheBaseDirectory() {
    assertThatThrownBy(() -> RuntimeDirectory.forDirectory("../outside"))
            .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> RuntimeDirectory.upgradePackages.subdirectory("../outside"))
            .isInstanceOf(IllegalArgumentException.class);
  }

}
