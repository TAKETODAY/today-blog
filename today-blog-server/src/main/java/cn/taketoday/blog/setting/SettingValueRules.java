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

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.List;

import cn.taketoday.blog.problem.CommonProblems;
import cn.taketoday.blog.problem.ProblemException;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 从设置项定义加载并校验单个设置值的规则。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/14
 */
record SettingValueRules(boolean integer, @Nullable BigDecimal minimum, @Nullable BigDecimal maximum,
        @Nullable Integer maxLength, List<String> allowedValues) {

  private static final SettingValueRules NONE = new SettingValueRules(false, null, null, null, List.of());

  private static final JsonMapper STRUCTURED_VALUE_MAPPER = JsonMapper.builder()
          .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
          .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
          .build();

  static SettingValueRules forDefinition(@Nullable Document rules, @Nullable String enumType, SettingValueType type) {
    if (enumType != null) {
      if (type != SettingValueType.enumeration || rules != null) {
        throw new IllegalArgumentException("enumType requires an enum setting without inline rules");
      }
      return new SettingValueRules(false, null, null, null,
              SettingEnumType.choices(enumType).stream().map(SettingEnumerable::getValue).toList());
    }
    if (rules == null) {
      if (type == SettingValueType.enumeration) {
        throw new IllegalArgumentException("Enum settings require rules.allowedValues");
      }
      return NONE;
    }
    if (type == SettingValueType.list || type == SettingValueType.map) {
      if (rules.integer != null || rules.minimum != null || rules.maximum != null
              || rules.maxLength != null || rules.allowedValues != null) {
        throw new IllegalArgumentException("List and map settings do not accept additional rules");
      }
      return NONE;
    }
    boolean numeric = rules.integer != null || rules.minimum != null || rules.maximum != null;
    boolean text = rules.maxLength != null || rules.allowedValues != null;
    if (!numeric && !text && type != SettingValueType.enumeration) {
      return NONE;
    }
    return switch (type) {
      case number -> {
        if (text) {
          throw new IllegalArgumentException("Number rules are integer, minimum and maximum");
        }
        BigDecimal minimum = rules.minimum;
        BigDecimal maximum = rules.maximum;
        if (minimum != null && maximum != null && minimum.compareTo(maximum) > 0) {
          throw new IllegalArgumentException("minimum must not exceed maximum");
        }
        yield new SettingValueRules(Boolean.TRUE.equals(rules.integer), minimum, maximum, null, List.of());
      }
      case string -> {
        if (numeric) {
          throw new IllegalArgumentException("String rules are maxLength and allowedValues");
        }
        BigDecimal length = rules.maxLength;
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
        List<String> allowedValues = rules.allowedValues == null ? List.of() : readAllowedValues(rules.allowedValues);
        yield new SettingValueRules(false, null, null, maxLength, allowedValues);
      }
      case enumeration -> {
        if (numeric || rules.maxLength != null || rules.allowedValues == null) {
          throw new IllegalArgumentException("Enum settings require rules.allowedValues");
        }
        yield new SettingValueRules(false, null, null, null, readAllowedValues(rules.allowedValues));
      }
      case bool -> throw new IllegalArgumentException("Boolean settings do not accept additional rules");
      case list, map -> throw new IllegalArgumentException("List and map settings do not accept additional rules");
    };
  }

  private static List<String> readAllowedValues(List<String> values) {
    if (values.isEmpty() || values.stream().distinct().count() != values.size()) {
      throw new IllegalArgumentException("allowedValues must contain distinct strings");
    }
    return List.copyOf(values);
  }

  @JsonAutoDetect(fieldVisibility = JsonAutoDetect.Visibility.ANY)
  static final class Document {

    @JsonSetter(nulls = Nulls.FAIL)
    private @Nullable Boolean integer;

    @JsonSetter(nulls = Nulls.FAIL)
    private @Nullable BigDecimal minimum;

    @JsonSetter(nulls = Nulls.FAIL)
    private @Nullable BigDecimal maximum;

    @JsonSetter(nulls = Nulls.FAIL)
    private @Nullable BigDecimal maxLength;

    @JsonSetter(nulls = Nulls.FAIL, contentNulls = Nulls.FAIL)
    private @Nullable List<String> allowedValues;
  }

  void validate(String name, SettingValueType type, @Nullable String value, boolean allowNull) {
    if (type == SettingValueType.string || type == SettingValueType.enumeration) {
      if (type == SettingValueType.string && allowedValues.isEmpty() && !allowNull && value != null && value.isBlank()) {
        throw ProblemException.of(CommonProblems.INVALID_REQUEST, "setting.value.required", name);
      }
      if (!allowedValues.isEmpty() && (value == null || !allowedValues.contains(value))) {
        if (SettingService.SITE_LOCALE.equals(name)) {
          throw ProblemException.of(CommonProblems.INVALID_REQUEST, "setting.site_locale.invalid");
        }
        throw ProblemException.of(CommonProblems.INVALID_REQUEST, "setting.value.allowed", name,
                String.join(", ", allowedValues));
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
    else if (type == SettingValueType.list || type == SettingValueType.map) {
      validateStructured(name, type, value);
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
        throw ProblemException.of(CommonProblems.INVALID_REQUEST,
                integer ? "setting.value.integer" : "setting.value.number", name);
      }
      if (minimum != null && number.compareTo(minimum) < 0) {
        throw ProblemException.of(CommonProblems.INVALID_REQUEST, "setting.value.minimum", name, minimum.toPlainString());
      }
      if (maximum != null && number.compareTo(maximum) > 0) {
        throw ProblemException.of(CommonProblems.INVALID_REQUEST, "setting.value.maximum", name, maximum.toPlainString());
      }
    }
  }

  private static void validateStructured(String name, SettingValueType type, @Nullable String value) {
    JsonNode parsed;
    try {
      parsed = value == null ? null : STRUCTURED_VALUE_MAPPER.readTree(value);
    }
    catch (JacksonException | IllegalArgumentException ex) {
      throw invalidStructuredValue(name, type);
    }
    boolean valid = type == SettingValueType.list
            ? parsed != null && parsed.isArray()
            : parsed != null && parsed.isObject();
    if (!valid) {
      throw invalidStructuredValue(name, type);
    }
  }

  private static ProblemException invalidStructuredValue(String name, SettingValueType type) {
    String message = type == SettingValueType.list ? "setting.value.list" : "setting.value.map";
    return ProblemException.of(CommonProblems.INVALID_REQUEST, message, name);
  }
}
