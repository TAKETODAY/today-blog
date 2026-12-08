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

package cn.taketoday.blog.web.console;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;

import cn.taketoday.blog.web.WebAPITest;
import infra.beans.factory.annotation.Autowired;
import infra.jdbc.core.JdbcOperations;
import infra.test.web.mock.assertj.MockMvcTester;
import infra.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/08
 */
@WebAPITest
@Transactional
class StatisticsHttpHandlerTests {

  @Autowired
  MockMvcTester mvc;

  @Autowired
  JdbcOperations jdbc;

  @BeforeEach
  void insertVisits() {
    jdbc.update("""
            insert into t_page_view (url, host, path, create_at, ip, os, browser) values
              ('https://analytics.test/', 'analytics.test', '/', '2026-11-01 23:59:59', '192.0.2.1', 'Test OS', 'Test Browser'),
              ('https://analytics.test/', 'analytics.test', '/', '2026-11-02 00:00:00', '192.0.2.1', 'Test OS', 'Test Browser'),
              ('https://analytics.test/', 'analytics.test', '/', '2026-11-02 23:59:59', '192.0.2.1', 'Test OS', 'Test Browser'),
              ('https://analytics.test/', 'analytics.test', '/', '2026-11-02 23:59:59', '192.0.2.2', 'Test OS', 'Test Browser'),
              ('https://analytics.test/', 'analytics.test', '/', '2026-11-03 00:00:00', '192.0.2.3', 'Test OS', 'Test Browser')
            """);
  }

  @Test
  void includesTheWholeEndDateForTrendsAndDimensions() {
    String range = "?from=2026-11-02&to=2026-11-02";
    mvc.get().uri("/api/statistics/pv" + range).assertThat().hasStatusOk().bodyJson()
            .convertTo(Map.class).satisfies(result -> assertThat(result)
                    .isEqualTo(Map.of("2026-11-02", Map.of("pv", 3, "ip", 2))));
    mvc.get().uri("/api/statistics/os" + range).assertThat().hasStatusOk().bodyJson()
            .extractingPath("$['Test OS']").isEqualTo(3);
    mvc.get().uri("/api/statistics/browser" + range).assertThat().hasStatusOk().bodyJson()
            .extractingPath("$['Test Browser']").isEqualTo(3);
  }

  @Test
  void queriesAllDatesWhenNoRangeIsProvided() {
    mvc.get().uri("/api/statistics/pv").assertThat().hasStatusOk().bodyJson()
            .extractingPath("$['2026-11-03'].pv").isEqualTo(1);
    mvc.get().uri("/api/statistics/os").assertThat().hasStatusOk().bodyJson()
            .extractingPath("$['Test OS']").isEqualTo(5);
  }

  @ParameterizedTest
  @ValueSource(strings = { "?from=2026-11-03&to=2026-11-02", "?from=2026-11-02" })
  void rejectsInvalidRanges(String range) {
    for (String type : new String[] { "pv", "os" }) {
      mvc.get().uri("/api/statistics/" + type + range).assertThat().hasStatus(400).bodyJson()
              .extractingPath("$.code").isEqualTo("request.date_range_invalid");
    }
  }
}
