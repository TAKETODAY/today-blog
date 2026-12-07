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

import java.nio.file.Path;

import cn.taketoday.blog.file.RuntimeDirectory;
import cn.taketoday.blog.util.FileUtils;
import infra.beans.factory.InitializationBeanPostProcessor;
import infra.context.annotation.AnnotationConfigApplicationContext;
import infra.web.multipart.parsing.DefaultMultipartParser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * 验证附件相对路径和 multipart 临时目录。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/11/23
 */
class RuntimeStorageTests {

  @Test
  void resolvesOldLocationsRelativeToTheUploadDirectory() {
    assertThat(FileUtils.relativeUploadPath("upload/image/photo.png")).isEqualTo("image/photo.png");
    assertThat(FileUtils.relativeUploadPath("/upload/image/photo.png")).isEqualTo("image/photo.png");
  }

  @Test
  void rejectsLocationsOutsideTheUploadDirectory() {
    assertThatIllegalArgumentException().isThrownBy(() -> FileUtils.relativeUploadPath("/var/data/photo.png"));
    assertThatIllegalArgumentException().isThrownBy(() -> FileUtils.relativeUploadPath("upload/../photo.png"));
  }

  @Test
  void usesTheSameDataRootForAttachmentsAndMultipartFiles() {
    try (var context = new AnnotationConfigApplicationContext()) {
      context.registerBean(InitializationBeanPostProcessor.class, AppConfig::multipartStorage);
      context.registerBean(DefaultMultipartParser.class, () -> {
        var parser = new DefaultMultipartParser();
        parser.setThreshold(32 * 1024);
        return parser;
      });
      context.refresh();

      var parser = context.getBean(DefaultMultipartParser.class);
      Path root = Path.of(System.getenv("TODAY_BLOG_RUNTIME_DIR"));
      assertThat(RuntimeDirectory.attachments.getPath()).isEqualTo(root.resolve("data/upload")).isDirectory();
      assertThat(RuntimeDirectory.tempFiles.getPath()).isEqualTo(root.resolve("tmp/files")).isDirectory();
      assertThat(RuntimeDirectory.siteBackups.getPath()).isEqualTo(root.resolve("backups/site"));
      assertThat(RuntimeDirectory.upgradePackages.getPath()).isEqualTo(root.resolve("upgrade/packages"));
      assertThat(RuntimeDirectory.databaseBackups.getPath()).isEqualTo(root.resolve("backups/db"));
      assertThat(RuntimeDirectory.backupJobs.getPath()).isEqualTo(root.resolve("backups/jobs"));
      assertThat(parser.getTempRepository()).isEqualTo(root.resolve("tmp/multipart")).isDirectory();
      assertThat(parser.getThreshold()).isEqualTo(32 * 1024);
    }
  }

}
