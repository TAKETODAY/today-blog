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

package cn.taketoday.blog.web.http;

import org.junit.jupiter.api.Test;

import cn.taketoday.blog.service.BloggerService;
import cn.taketoday.blog.web.WebAPITest;
import infra.beans.factory.annotation.Autowired;
import infra.http.HttpStatus;
import infra.http.MediaType;
import infra.test.web.mock.assertj.MockMvcTester;

import static infra.session.HeaderSessionIdResolver.HEADER_AUTHENTICATION_INFO;

@WebAPITest
class AuthHttpHandlerTests {

  @Autowired
  private MockMvcTester mvc;

  @Autowired
  private BloggerService bloggers;

  @Test
  void anonymousSessionProbeReturnsNoContent() {
    mvc.get().uri("/api/auth")
            .header(HEADER_AUTHENTICATION_INFO, "anonymous-auth")
            .assertThat().hasStatus(HttpStatus.NO_CONTENT).body().isEmpty();
  }

  @Test
  void authenticatedSessionProbeReturnsBlogger() {
    mvc.get().uri("/api/auth")
            .assertThat().hasStatusOk().bodyJson()
            .extractingPath("$.email").isEqualTo(bloggers.findCurrentAccount().getEmail());
  }

  @Test
  void removedUserManagementRouteIsUnavailable() {
    mvc.get().uri("/api/console/users").assertThat().hasStatus(HttpStatus.NOT_FOUND);
  }

  @Test
  void anonymousProfileUpdateStillRequiresAuthentication() {
    mvc.put().uri("/api/auth")
            .header(HEADER_AUTHENTICATION_INFO, "anonymous-auth")
            .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"tester\"}")
            .assertThat().hasStatus(HttpStatus.UNAUTHORIZED);
  }
}
