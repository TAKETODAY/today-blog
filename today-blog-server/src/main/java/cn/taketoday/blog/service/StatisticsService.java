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

package cn.taketoday.blog.service;

import org.jspecify.annotations.Nullable;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import cn.taketoday.blog.model.enums.StatisticsField;
import cn.taketoday.blog.model.form.PageViewStatistics;
import cn.taketoday.blog.problem.CommonProblems;
import cn.taketoday.blog.problem.ProblemException;
import infra.jdbc.core.JdbcOperations;
import infra.jdbc.core.PreparedStatementCallback;
import infra.stereotype.Service;
import infra.web.server.InternalServerException;
import lombok.RequiredArgsConstructor;

/**
 * @author TODAY 2021/2/8 22:02
 */
@Service
@RequiredArgsConstructor
public class StatisticsService {

  private final JdbcOperations template;

  public Map<String, Integer> analyze(StatisticsField type, @Nullable LocalDate from, @Nullable LocalDate to) {
    boolean hasPeriod = hasPeriod(from, to);
    String column = "`" + type.name() + "`";
    String sql = "SELECT " + column + ", COUNT(*) AS total FROM t_page_view WHERE " + column + " IS NOT NULL"
            + (hasPeriod ? " AND create_at >= ? AND create_at < ?" : "")
            + " GROUP BY " + column + " ORDER BY total DESC, " + column;
    try {
      return template.execute(sql, (PreparedStatementCallback<Map<String, Integer>>) ps -> {
        if (hasPeriod) {
          bindPeriod(ps, from, to);
        }
        Map<String, Integer> ret = new LinkedHashMap<>();
        try (final ResultSet result = ps.executeQuery()) {
          while (result.next()) {
            String key = result.getString(1);
            int count = result.getInt(2);
            ret.put(key, count);
          }
        }
        return ret;
      });
    }
    catch (Exception e) {
      throw new InternalServerException("查询出错", e);
    }
  }

  public Map<String, PageViewStatistics> analyzePageView(@Nullable LocalDate from, @Nullable LocalDate to) {
    boolean hasPeriod = hasPeriod(from, to);
    String sql = "SELECT DATE(create_at) AS day, COUNT(DISTINCT ip), COUNT(*) FROM t_page_view"
            + (hasPeriod ? " WHERE create_at >= ? AND create_at < ?" : "") + " GROUP BY day ORDER BY day";

    try {
      return template.execute(sql, (PreparedStatementCallback<Map<String, PageViewStatistics>>) ps -> {
        if (hasPeriod) {
          bindPeriod(ps, from, to);
        }

        LinkedHashMap<String, PageViewStatistics> statistics = new LinkedHashMap<>();

        try (ResultSet result = ps.executeQuery()) {
          while (result.next()) {
            PageViewStatistics viewStatistics = new PageViewStatistics();
            viewStatistics.ip = result.getInt(2);
            viewStatistics.pv = result.getInt(3);
            String key = result.getString(1);

            statistics.put(key, viewStatistics);
          }
        }

        return statistics;
      });
    }
    catch (Exception e) {
      throw new InternalServerException("查询出错", e);
    }
  }

  private static boolean hasPeriod(@Nullable LocalDate from, @Nullable LocalDate to) {
    if (from == null && to == null) {
      return false;
    }
    if (from == null || to == null || to.isBefore(from) || from.getYear() < 1000
            || !to.isBefore(LocalDate.of(9999, 12, 31))) {
      throw new ProblemException(CommonProblems.DATE_RANGE_INVALID);
    }
    return true;
  }

  private static void bindPeriod(PreparedStatement ps, @Nullable LocalDate from, @Nullable LocalDate to) throws SQLException {
    ps.setObject(1, from);
    ps.setObject(2, Objects.requireNonNull(to).plusDays(1));
  }

}
