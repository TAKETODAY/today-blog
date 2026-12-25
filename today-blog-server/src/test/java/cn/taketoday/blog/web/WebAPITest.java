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

package cn.taketoday.blog.web;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.net.ServerSocket;
import java.nio.file.Path;
import java.util.UUID;

import infra.context.ApplicationContextInitializer;
import infra.context.ConfigurableApplicationContext;
import infra.core.ApplicationTemp;
import infra.resttestclient.config.AutoConfigureRestTestClient;
import infra.test.app.context.InfraTest;
import infra.test.context.ActiveProfiles;
import infra.test.context.ContextConfiguration;
import infra.test.context.support.TestPropertySourceUtils;
import infra.webmvc.test.config.AutoConfigureMockMvc;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 3.3 2026/4/27 13:20
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@AutoLogin
@AutoConfigureMockMvc
@AutoConfigureRestTestClient
@ActiveProfiles("test")
@ContextConfiguration(initializers = WebAPITest.DatabaseInitializer.class)
@InfraTest
public @interface WebAPITest {

  final class DatabaseInitializer implements ApplicationContextInitializer {

    @Override
    public void initialize(ConfigurableApplicationContext context) {
      int port;
      try (var socket = new ServerSocket(0)) {
        port = socket.getLocalPort();
      }
      catch (IOException ex) {
        throw new UncheckedIOException("Cannot allocate a MariaDB port for Web API tests", ex);
      }

      String instanceName = "blog-test-" + UUID.randomUUID();
      Path directory = ApplicationTemp.instance.getDir().resolve(instanceName);
      // macOS 上的系统临时目录可能超过 Unix 套接字的路径长度限制。
      String socketPath = "/tmp/" + instanceName + ".sock";
      TestPropertySourceUtils.addInlinedPropertiesToEnvironment(context,
              "mariadb4j.port=" + port,
              "mariadb4j.socket=" + socketPath,
              "mariadb4j.base-dir=" + directory,
              "mariadb4j.data-dir=" + directory.resolve("data"),
              "mariadb4j.tmp-dir=" + directory.resolve("tmp"));
    }
  }

}
