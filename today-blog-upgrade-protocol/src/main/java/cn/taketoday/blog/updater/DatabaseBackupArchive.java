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

package cn.taketoday.blog.updater;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

import cn.taketoday.blog.file.RuntimeDirectory;
import cn.taketoday.blog.file.StoredPath;

/**
 * CLI 和网站共用的数据库备份归档布局与只读校验。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/07
 */
public final class DatabaseBackupArchive {

  public static final String FILE_NAME = "database.sql.gz";

  private final UpgradeFiles files;

  public DatabaseBackupArchive(UpgradeFiles files) {
    this.files = files;
  }

  public static Path directory(UpgradeFiles files) throws IOException {
    Path root = RuntimeDirectory.backups.getPath("db");
    files.verifyTrusted(root, false);
    if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
      throw new IOException("数据库备份目录未就绪");
    }
    return root;
  }

  public Path resolve(String location) throws IOException {
    Path relative = StoredPath.parse(location);
    if (relative.getNameCount() != 2 || !relative.getFileName().toString().equals(FILE_NAME)) {
      throw new IOException("不是受管理的数据库备份文件");
    }
    files.checkId(relative.getName(0).toString());
    Path archive = directory(files).resolve(relative);
    files.verifyTrusted(archive, false);
    if (!Files.isRegularFile(archive, LinkOption.NOFOLLOW_LINKS) || !Files.isReadable(archive)) {
      throw new IOException("数据库备份文件不可读取");
    }
    return archive;
  }

}
