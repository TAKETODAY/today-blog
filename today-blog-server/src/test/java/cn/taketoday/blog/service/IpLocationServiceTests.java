/*
 * Copyright 2017 - 2024 the original author or authors.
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

package cn.taketoday.blog.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 3.2 2024/11/14 23:00
 */
class IpLocationServiceTests {

  private final IpLocationService service = new IpLocationService();

  @AfterEach
  void closeService() {
    service.destroy();
  }

  @Test
  void lookup() {
    assertThat(service.lookup("8.8.8.8")).isNotNull();
  }

  @Test
  void closingOneServiceDoesNotAffectAnother() {
    var other = new IpLocationService();
    other.destroy();

    assertThat(service.lookup("8.8.8.8")).isNotNull();
  }

}
