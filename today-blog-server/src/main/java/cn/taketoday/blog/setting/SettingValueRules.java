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

package cn.taketoday.blog.setting;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import cn.taketoday.blog.problem.CommonProblems;
import cn.taketoday.blog.problem.ProblemException;

/**
 * 从设置项定义加载并校验单个设置值的规则。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/14
 */
record SettingValueRules(boolean integer, @Nullable BigDecimal minimum, @Nullable BigDecimal maximum,
        @Nullable Integer maxLength, List<String> allowedValues) {

  private static final Set<String> NUMERIC_RULES = Set.of("integer", "minimum", "maximum");

  private static final Set<String> TEXT_RULES = Set.of("maxLength", "allowedValues");

  private static final SettingValueRules NONE = new SettingValueRules(false, null, null, null, List.of());

  static SettingValueRules read(@Nullable Object source, SettingValueType type) {
    if (!(source instanceof Map<?, ?> rules)) {
      throw new IllegalArgumentException("rules must be an object");
    }
    if (rules.isEmpty() && type != SettingValueType.enumeration) {
      return NONE;
    }
    return switch (type) {
      case number -> {
        if (!NUMERIC_RULES.containsAll(rules.keySet())) {
          throw new IllegalArgumentException("Number rules are integer, minimum and maximum");
        }
        Object integer = rules.get("integer");
        if (rules.containsKey("integer") && !(integer instanceof Boolean)) {
          throw new IllegalArgumentException("integer must be a boolean");
        }
        BigDecimal minimum = bound(rules, "minimum");
        BigDecimal maximum = bound(rules, "maximum");
        if (minimum != null && maximum != null && minimum.compareTo(maximum) > 0) {
          throw new IllegalArgumentException("minimum must not exceed maximum");
        }
        yield new SettingValueRules(Boolean.TRUE.equals(integer), minimum, maximum, null, List.of());
      }
      case string -> {
        if (!TEXT_RULES.containsAll(rules.keySet())) {
          throw new IllegalArgumentException("String rules are maxLength and allowedValues");
        }
        BigDecimal length = bound(rules, "maxLength");
        Integer maxLength;
        try {
          maxLength = length == null ? null : length.intValueExact();
        }
        catch (ArithmeticException ex) {
          throw new IllegalArgumentException("maxLength must be a non-negative integer", ex);
        }
        if (maxLength != null && maxLength < 0) {
          throw new IllegalArgumentException("maxLength must not be negative");
        }
        List<String> allowedValues = List.of();
        if (rules.containsKey("allowedValues")) {
          allowedValues = readAllowedValues(rules.get("allowedValues"));
        }
        yield new SettingValueRules(false, null, null, maxLength, allowedValues);
      }
      case enumeration -> {
        if (!rules.keySet().equals(Set.of("allowedValues"))) {
          throw new IllegalArgumentException("Enum settings require rules.allowedValues");
        }
        yield new SettingValueRules(false, null, null, null, readAllowedValues(rules.get("allowedValues")));
      }
      case bool -> throw new IllegalArgumentException("Boolean settings do not accept additional rules");
    };
  }

  static SettingValueRules forDefinition(Map<?, ?> fields, SettingValueType type) {
    if (fields.containsKey("enumType")) {
      if (type != SettingValueType.enumeration || !(fields.get("enumType") instanceof String enumType)
              || fields.containsKey("rules")) {
        throw new IllegalArgumentException("enumType requires an enum setting without inline rules");
      }
      return new SettingValueRules(false, null, null, null,
              SettingEnumType.choices(enumType).stream().map(SettingEnumType.Choice::value).toList());
    }
    if (type == SettingValueType.enumeration || fields.containsKey("rules")) {
      return read(fields.get("rules"), type);
    }
    return NONE;
  }

  private static List<String> readAllowedValues(@Nullable Object source) {
    if (!(source instanceof List<?> values) || values.isEmpty()
            || !values.stream().allMatch(String.class::isInstance)
            || values.stream().distinct().count() != values.size()) {
      throw new IllegalArgumentException("allowedValues must contain distinct strings");
    }
    return values.stream().map(String.class::cast).toList();
  }

  private static @Nullable BigDecimal bound(Map<?, ?> rules, String key) {
    if (!rules.containsKey(key)) {
      return null;
    }
    if (!(rules.get(key) instanceof Number value)) {
      throw new IllegalArgumentException(key + " must be a number");
    }
    return new BigDecimal(value.toString());
  }

  void validate(String name, SettingValueType type, @Nullable String value) {
    if (type == SettingValueType.string || type == SettingValueType.enumeration) {
      if (!allowedValues.isEmpty() && (value == null || !allowedValues.contains(value))) {
        if (SettingService.SITE_LOCALE.equals(name)) {
          throw ProblemException.of(CommonProblems.INVALID_REQUEST, "setting.site_locale.invalid");
        }
        throw ProblemException.of(CommonProblems.INVALID_REQUEST, "setting.value.allowed", name, String.join(", ", allowedValues));
      }
      if (value != null && maxLength != null && value.length() > maxLength) {
        throw ProblemException.of(CommonProblems.INVALID_REQUEST, "setting.value.max_length", name, maxLength.toString());
      }
    }
    else if (type == SettingValueType.bool) {
      if (!"true".equals(value) && !"false".equals(value)) {
        throw ProblemException.of(CommonProblems.INVALID_REQUEST, "setting.value.boolean", name);
      }
    }
    else {
      BigDecimal number;
      try {
        if (value == null) {
          throw new NumberFormatException();
        }
        number = integer ? BigDecimal.valueOf(Integer.parseInt(value)) : new BigDecimal(value);
      }
      catch (NumberFormatException ex) {
        throw ProblemException.of(CommonProblems.INVALID_REQUEST, integer ? "setting.value.integer" : "setting.value.number", name);
      }
      if (minimum != null && number.compareTo(minimum) < 0) {
        throw ProblemException.of(CommonProblems.INVALID_REQUEST, "setting.value.minimum", name, minimum.toPlainString());
      }
      if (maximum != null && number.compareTo(maximum) > 0) {
        throw ProblemException.of(CommonProblems.INVALID_REQUEST, "setting.value.maximum", name, maximum.toPlainString());
      }
    }
  }
}
