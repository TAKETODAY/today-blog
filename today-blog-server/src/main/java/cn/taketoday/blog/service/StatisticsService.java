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
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import cn.taketoday.blog.model.IpLocation;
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

  private final IpLocationService ipLocations;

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

  /**
   * 按国家或地区、省份和城市汇总 PV。只有 IP 的历史记录按 IP 分组后再定位。
   */
  public VisitGeography analyzeVisitGeography(@Nullable LocalDate from, @Nullable LocalDate to) {
    boolean hasPeriod = hasPeriod(from, to);
    String sql = """
            SELECT TRIM(ip_country) AS country, TRIM(ip_province) AS province, TRIM(ip_city) AS city,
                   CASE WHEN ip_country IS NULL OR TRIM(ip_country) IN ('', '*', 'UNKNOWN', '0')
                        THEN NULLIF(TRIM(ip), '') END AS lookup_ip, COUNT(*) AS pv
            FROM t_page_view
            """ + (hasPeriod ? "WHERE create_at >= ? AND create_at < ?\n" : "")
            + "GROUP BY country, province, city, lookup_ip";
    return template.execute(sql, (PreparedStatementCallback<VisitGeography>) ps -> {
      if (hasPeriod) {
        bindPeriod(ps, from, to);
      }
      Map<VisitLocation, Long> counts = new HashMap<>();
      long unknownPv = 0;
      try (ResultSet result = ps.executeQuery()) {
        while (result.next()) {
          VisitLocation location = visitLocation(result);
          long pv = result.getLong("pv");
          if (location == null) {
            unknownPv += pv;
          }
          else {
            counts.merge(location, pv, Long::sum);
          }
        }
      }
      var locations = counts.entrySet().stream()
              .map(entry -> new LocationPageViews(entry.getKey().country(), entry.getKey().province(),
                      entry.getKey().city(), entry.getValue()))
              .sorted(Comparator.comparingLong(LocationPageViews::pv).reversed()
                      .thenComparing(LocationPageViews::country)
                      .thenComparing(LocationPageViews::province, Comparator.nullsFirst(Comparator.naturalOrder()))
                      .thenComparing(LocationPageViews::city, Comparator.nullsFirst(Comparator.naturalOrder())))
              .toList();
      return new VisitGeography(locations, unknownPv);
    });
  }

  private @Nullable VisitLocation visitLocation(ResultSet result) throws SQLException {
    String country = regionName(result.getString("country"));
    if (country != null) {
      return new VisitLocation(country, regionName(result.getString("province")), regionName(result.getString("city")));
    }
    String ip = result.getString("lookup_ip");
    if (ip != null) {
      try {
        IpLocation location = ipLocations.lookup(ip);
        if (location != null) {
          country = regionName(location.getCountry());
          if (country != null) {
            return new VisitLocation(country, regionName(location.getProvince()), regionName(location.getCity()));
          }
        }
      }
      catch (IllegalArgumentException ignored) {
        // 历史数据可能包含无效的 IP 地址。
      }
    }
    return null;
  }

  private static @Nullable String regionName(@Nullable String value) {
    if (value == null || value.isBlank() || value.equals("0") || value.equals(IpLocation.UNKNOWN)
            || value.equalsIgnoreCase("UNKNOWN") || value.equalsIgnoreCase(IpLocation.LAN) || value.equals("内网IP")) {
      return null;
    }
    return value.strip();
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

  public record VisitGeography(List<LocationPageViews> locations, long unknownPv) {
  }

  public record LocationPageViews(String country, @Nullable String province, @Nullable String city, long pv) {
  }

  private record VisitLocation(String country, @Nullable String province, @Nullable String city) {
  }

}
