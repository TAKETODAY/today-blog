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

import java.util.List;

import cn.taketoday.blog.config.BlogEnvironment;
import cn.taketoday.blog.updater.DatabaseBackupFactory;
import cn.taketoday.blog.updater.ReleaseMappings;
import cn.taketoday.blog.updater.UpgradeFiles;
import cn.taketoday.blog.updater.UpgradePackage;
import infra.aot.hint.annotation.RegisterReflection;
import infra.app.ApplicationRunner;
import infra.app.Banner;
import infra.app.InfraApplication;
import infra.beans.factory.ObjectProvider;
import infra.beans.factory.annotation.Autowired;
import infra.context.annotation.Bean;
import infra.context.annotation.ReflectiveScan;

import static infra.app.Application.forNormalApplication;

/**
 * 使用普通 infra 应用上下文执行一条运维命令，不启动 Web 服务。
 *
 * @author <a href="https://github.com/TAKETODAY">海子 Yang</a>
 * @since 4.0
 */
@ReflectiveScan
@RegisterReflection(classes = Autowired.class)
@InfraApplication(proxyBeanMethods = false)
public class BlogCliApplication {

  public static void main(String[] args) {
    forNormalApplication(BlogCliApplication.class)
            .bannerMode(Banner.Mode.OFF)
            .run(args)
            .close();
  }

  @Bean
  UpgradeFiles upgradeFiles() {
    return new UpgradeFiles();
  }

  @Bean
  UpgradePackage upgradePackage() {
    return new UpgradePackage();
  }

  @Bean
  ReleaseMappings releaseMappings() {
    return new ReleaseMappings();
  }

  @Bean
  InstallWizard installWizard(UpgradeFiles files) {
    return new InstallWizard(BlogEnvironment.system().installDir(), files);
  }

  @Bean
  DatabaseBackupFactory databaseBackupFactory(UpgradeFiles files) {
    return new DatabaseBackupFactory(files);
  }

  @Bean
  ApiServiceControl serviceControl(UpgradeFiles files) {
    var environment = BlogEnvironment.system();
    return switch (environment.serviceManager()) {
      case DIRECT -> new ProcessServiceControl(environment.installDir(), environment.healthUrl(),
              List.of(environment.apiLauncherExecutable().toString()), files);
      case SYSTEMD -> new SystemdServiceControl(environment.installDir(), environment.healthUrl(), files);
    };
  }

  @Bean
  DataCommands dataCommands(UpgradeFiles files, DatabaseBackupFactory backups) {
    return new DataCommands(files, backups, BlogEnvironment.system().dataPolicyFile());
  }

  @Bean
  ApplicationRunner commandRunner(UpgradeFiles files, UpgradePackage packages, ReleaseMappings mappings,
          ObjectProvider<UpgradeTaskStore> stores, DatabaseBackupFactory backups, ApiServiceControl service,
          InstallWizard wizard, DataCommands data) {
    var environment = BlogEnvironment.system();
    return new BlogCommands(environment.installDir(), environment.releaseMappingRootsFile(),
            files, packages, mappings, stores, backups, service, wizard, data);
  }

}
