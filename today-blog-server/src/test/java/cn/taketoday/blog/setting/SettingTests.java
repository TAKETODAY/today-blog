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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Map;
import java.util.stream.Stream;

import cn.taketoday.blog.mail.SmtpSecurity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link Setting} 的类型转换和读取测试。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/20
 */
class SettingTests {

  @Test
  void stringSettingReadsValueAndExposesId() {
    Setting<String> setting = Setting.forString("site.name");

    assertThat(setting.id()).isEqualTo("site.name");
    assertThat(setting.get(Map.of("site.name", "TODAY Blog")::get)).isEqualTo("TODAY Blog");
  }

  @Test
  void missingValueReturnsNull() {
    Setting<String> setting = Setting.forString("site.name");

    assertThat(setting.get(Map.<String, String>of()::get)).isNull();
  }

  @Test
  void booleanSettingReadsTrue() {
    Setting<Boolean> setting = Setting.forBoolean("comment.check");

    assertThat(setting.get(Map.of("comment.check", "true")::get)).isTrue();
  }

  @Test
  void booleanSettingReadsFalse() {
    Setting<Boolean> setting = Setting.forBoolean("comment.check");

    assertThat(setting.get(Map.of("comment.check", "false")::get)).isFalse();
  }

  @Test
  void booleanSettingRejectsUnsupportedValue() {
    Setting<Boolean> setting = Setting.forBoolean("comment.check");

    assertThatThrownBy(() -> setting.get(Map.of("comment.check", "yes")::get))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("Unsupported boolean setting value: yes");
  }

  @Test
  void booleanSettingIsEmptyWhenValueIsMissing() {
    Setting<Boolean> setting = Setting.forBoolean("comment.check");

    assertThat(setting.optional(Map.<String, String>of()::get)).isEmpty();
  }

  @Test
  void requiredSettingReturnsConvertedValue() {
    Setting<Integer> setting = Setting.forInteger("mail.smtp.port");

    assertThat(setting.required(Map.of("mail.smtp.port", "587")::get)).isEqualTo(587);
  }

  @Test
  void requiredSettingRejectsMissingValue() {
    Setting<String> setting = Setting.forString("site.name");

    assertThatThrownBy(() -> setting.required(Map.<String, String>of()::get))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("缺少设置: site.name");
  }

  @Test
  void requiredSettingAcceptsEmptyString() {
    Setting<String> setting = Setting.forString("site.name");

    assertThat(setting.required(Map.of("site.name", "")::get)).isEmpty();
  }

  @Test
  void optionalSettingContainsConvertedValue() {
    Setting<Integer> setting = Setting.forInteger("mail.smtp.port");

    assertThat(setting.optional(Map.of("mail.smtp.port", "587")::get)).contains(587);
  }

  @Test
  void optionalSettingIsEmptyWhenValueIsMissing() {
    Setting<String> setting = Setting.forString("site.name");

    assertThat(setting.optional(Map.<String, String>of()::get)).isEmpty();
  }

  @Test
  void integerSettingConvertsValue() {
    Setting<Integer> setting = Setting.forInteger("mail.smtp.port");

    assertThat(setting.get(Map.of("mail.smtp.port", "587")::get)).isEqualTo(587);
  }

  @ParameterizedTest
  @MethodSource("numberTypes")
  void numberSettingConvertsSupportedNumberTypes(Class<? extends Number> type, String raw, Number expected) {
    Setting<? extends Number> setting = Setting.forNumber("number", type);

    assertThat(setting.get(Map.of("number", raw)::get)).isEqualTo(expected);
  }

  static Stream<Arguments> numberTypes() {
    return Stream.of(
            Arguments.of(Byte.class, "7", Byte.valueOf((byte) 7)),
            Arguments.of(Short.class, "1024", Short.valueOf((short) 1024)),
            Arguments.of(Integer.class, "65536", Integer.valueOf(65536)),
            Arguments.of(Long.class, "9223372036854770000", Long.valueOf(9223372036854770000L)),
            Arguments.of(Float.class, "1.25", Float.valueOf(1.25F)),
            Arguments.of(Double.class, "3.1415926", Double.valueOf(3.1415926)),
            Arguments.of(BigInteger.class, "12345678901234567890", new BigInteger("12345678901234567890")),
            Arguments.of(BigDecimal.class, "12345.67890", new BigDecimal("12345.67890")));
  }

  @Test
  void numberSettingRejectsInvalidValue() {
    Setting<Integer> setting = Setting.forNumber("number", Integer.class);

    assertThatThrownBy(() -> setting.get(Map.of("number", "not-a-number")::get))
            .isInstanceOf(NumberFormatException.class);
  }

  @Test
  void enumerationSettingMatchesPersistentValue() {
    Setting<SmtpSecurity> setting = Setting.forEnumeration("mail.smtp.security", SmtpSecurity.class);

    assertThat(setting.get(Map.of("mail.smtp.security", "starttls")::get)).isEqualTo(SmtpSecurity.STARTTLS);
  }

  @Test
  void enumerationSettingRejectsUnknownValue() {
    Setting<SmtpSecurity> setting = Setting.forEnumeration("mail.smtp.security", SmtpSecurity.class);

    assertThatThrownBy(() -> setting.get(Map.of("mail.smtp.security", "unknown")::get))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("Unsupported setting value: unknown");
  }

  @Test
  void numberSettingRequiresType() {
    assertThatThrownBy(() -> Setting.forNumber("number", null))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("type is required");
  }

  @Test
  void enumerationSettingRequiresType() {
    assertThatThrownBy(() -> Setting.forEnumeration("setting", null))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("type is required");
  }

}
