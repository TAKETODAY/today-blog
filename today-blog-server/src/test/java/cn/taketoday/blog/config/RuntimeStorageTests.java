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
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import cn.taketoday.blog.file.FileOperations.Layout;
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

  @TempDir
  Path temp;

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
  void storesMultipartFilesUnderRuntimeTmpWithoutChangingTheUploadThreshold() {
    Path root = temp.resolve("custom-runtime");
    try (var context = new AnnotationConfigApplicationContext()) {
      context.registerBean(Layout.class, () -> new Layout(root));
      context.registerBean(InitializationBeanPostProcessor.class,
              () -> AppConfig.multipartStorage(context.getBeanProvider(Layout.class)));
      context.registerBean(DefaultMultipartParser.class, () -> {
        var parser = new DefaultMultipartParser();
        parser.setThreshold(32 * 1024);
        return parser;
      });
      context.refresh();

      var parser = context.getBean(DefaultMultipartParser.class);
      assertThat(parser.getTempRepository()).isEqualTo(root.resolve("tmp/multipart")).isDirectory();
      assertThat(parser.getThreshold()).isEqualTo(32 * 1024);
    }
  }

}
