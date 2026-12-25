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
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Properties;
import java.util.Set;

import cn.taketoday.blog.backup.BackupOperations;
import cn.taketoday.blog.backup.DatabaseBackupFactory;
import cn.taketoday.blog.backup.SiteBackup;
import cn.taketoday.blog.config.BlogEnvironment;
import cn.taketoday.blog.file.RuntimeDirectory;
import cn.taketoday.blog.updater.BackupJob;
import cn.taketoday.blog.updater.BackupType;
import cn.taketoday.blog.updater.UpgradeFiles;
import cn.taketoday.blog.updater.UpgradeOptions;
import cn.taketoday.blog.updater.UpgradePackage;
import infra.app.ApplicationArguments;
import infra.app.ApplicationRunner;
import infra.beans.factory.ObjectProvider;

/**
 * CLI 的命令分发及运维操作。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/11/20
 */
final class BlogCommands implements ApplicationRunner {

  private static final String USAGE = """
          用法: today-blog <命令>
            start                       启动 API
            stop                        停止 API
            restart                     重启 API 并等待当前构建健康
            install --wizard            启动首次安装浏览器向导
            upgrade --task-id <ID>      执行已提交的升级任务
            data <命令>                 统一管理备份、升级包和日志（data --help）
            backup-site                 停写并生成加密的整站恢复点（systemd）
            backup-site --types <模块>   选择逗号分隔的模块，或 all
                                        DATABASE,ATTACHMENTS,WEBSITE,CONFIGURATION,RELEASE,OSS,LOGS
            backup-site --status        查看后台备份执行入口的就绪状态
            restore-site --help         从加密备份按模块恢复到新目录
            settings migrate-secrets --offline  加密旧敏感值
            settings rotate-secrets --offline   按活动密钥重加密敏感值
            settings verify-secrets --offline   核验敏感值和密钥是否匹配
            --help                      显示帮助
          """;

  private final Path root;
  private final UpgradeFiles files;
  private final UpgradePackage packages;
  private final ObjectProvider<UpgradeTaskStore> stores;
  private final DatabaseBackupFactory backups;
  private final ApiServiceControl service;

  private final InstallWizard wizard;

  private final DataCommands data;

  BlogCommands(Path root, UpgradeFiles files, UpgradePackage packages,
          ObjectProvider<UpgradeTaskStore> stores, DatabaseBackupFactory backups,
          ApiServiceControl service, InstallWizard wizard, DataCommands data) {
    this.root = root;
    this.files = files;
    this.packages = packages;
    this.stores = stores;
    this.backups = backups;
    this.service = service;
    this.wizard = wizard;
    this.data = data;
  }

  @Override
  public void run(ApplicationArguments arguments) throws Exception {
    String[] args = arguments.getSourceArgs();
    if (args.length == 0 || (args.length == 1 && args[0].equals("--help"))) {
      System.out.print(USAGE);
    }
    else if (args[0].equals("data")) {
      data.run(java.util.Arrays.copyOfRange(args, 1, args.length));
    }
    else if (args.length == 3 && args[0].equals("settings") && args[2].equals("--offline")) {
      var operation = switch (args[1]) {
        case "migrate-secrets" -> SecretSettingsCommand.Operation.MIGRATE;
        case "rotate-secrets" -> SecretSettingsCommand.Operation.ROTATE;
        case "verify-secrets" -> SecretSettingsCommand.Operation.VERIFY;
        default -> throw new IllegalArgumentException(USAGE);
      };
      try (var channel = FileChannel.open(root.resolve("upgrade.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
              var lock = channel.tryLock()) {
        if (lock == null || (service instanceof SystemdServiceControl systemd && systemd.running())) {
          throw new IllegalStateException("请先停止所有 API 实例和其他写入方，并结束正在运行的运维任务");
        }
        SecretSettingsCommand.run(files, operation);
      }
    }
    else if (args[0].equals("restore-site")) {
      new SiteRestore(files, packages).run(args);
    }
    else if (args.length == 2 && args[0].equals("backup-site") && args[1].equals("--status")) {
      var readiness = new BackupOperations(files).readiness();
      if (readiness.ready()) {
        System.out.println("后台备份提交入口已就绪: " + BackupType.encode(readiness.types()));
        System.out.println("允许异地上传: " + readiness.offsite());
      }
      else {
        System.out.println("后台备份提交入口未就绪: " + readiness.reason());
      }
    }
    else if (args.length == 1) {
      switch (args[0]) {
        case "start", "stop", "restart" -> controlApi(args[0]);
        case "backup-site" -> backupSite(BackupType.recommended(), null);
        default -> throw new IllegalArgumentException(USAGE);
      }
    }
    else if (args.length == 3 && args[0].equals("backup-site") && args[1].equals("--types")) {
      backupSite(BackupType.parse(args[2]), null);
    }
    else if (args.length == 3 && args[0].equals("backup-site") && args[1].equals("--job")) {
      new BackupOperations(files).execute(BackupJob.parse(args[2]), job -> backupSite(job.types(), job.offsite()));
    }
    else if (args.length == 3 && args[0].equals("upgrade") && args[1].equals("--task-id")) {
      upgrade(args[2]);
    }
    else if (args.length == 3 && args[0].equals("prepare-release")) {
      prepareRelease(Path.of(args[1]), Path.of(args[2]));
    }
    else if (args.length == 2 && args[0].equals("install") && args[1].equals("--wizard")) {
      wizard.run();
    }
    else {
      throw new IllegalArgumentException(USAGE);
    }
  }

  private Path backupSite(Set<BackupType> types, Boolean uploadOffsite) throws Exception {
    if (!(service instanceof SystemdServiceControl systemd)) {
      throw new IOException("整站备份目前仅支持 systemd 部署");
    }
    SiteBackup backup = new SiteBackup(files, packages, root, systemd, backups);
    Path config = BlogEnvironment.system().siteBackupConfigFile();
    return backup.create(config, types, uploadOffsite);
  }

  private void controlApi(String command) throws Exception {
    try (var channel = FileChannel.open(root.resolve("upgrade.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            var lock = channel.tryLock()) {
      if (lock == null) {
        throw new IllegalStateException("已有升级任务或 API 管理命令运行");
      }
      switch (command) {
        case "start" -> service.start();
        case "stop" -> service.stop();
        case "restart" -> service.restartAndWait(UpgradeOptions.defaults().healthTimeoutSeconds());
      }
    }
  }

  private void upgrade(String taskId) throws Exception {
    files.checkId(taskId);
    long id = Long.parseLong(taskId);
    UpgradeTaskStore store = stores.get();
    UpgradeExecutor executor = new UpgradeExecutor(root, RuntimeDirectory.upgrade.getPath("packages"), files, packages,
            service, store, (backupId, timeout) -> backups.configured().create(backupId, timeout));
    if (!executor.execute(store.load(id))) {
      throw new IOException("升级未成功，已回滚到旧版本；请查看任务 " + id + " 的记录");
    }
  }

  private void prepareRelease(Path archive, Path target) throws Exception {
    var manifest = packages.verify(archive);
    packages.extract(archive, Files.createDirectory(target), manifest);
    if (!target.resolve("api/bin/blog-api").toFile().setExecutable(true, false)) {
      throw new IOException("无法设置启动权限");
    }
    Properties metadata = new Properties();
    metadata.setProperty("version", manifest.version());
    metadata.setProperty("build", Long.toString(manifest.build()));
    metadata.setProperty("frontendMode", manifest.frontendMode());
    files.write(target.resolve("release.properties"), metadata);
  }

}
