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

import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

import infra.util.Assert;
import infra.util.NumberUtils;

/**
 * 可复用的设置属性定义，集中声明设置键和类型转换规则。
 *
 * @param <T> 设置值类型
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/19
 */
public final class Setting<T> {

  private final String id;

  private final Function<String, T> converter;

  private Setting(String id, Function<String, T> converter) {
    this.id = Objects.requireNonNull(id);
    this.converter = Objects.requireNonNull(converter);
  }

  /**
   * 创建字符串设置属性。
   *
   * @param name 设置键
   * @return 设置属性
   */
  public static Setting<String> forString(String name) {
    return new Setting<>(name, Function.identity());
  }

  /**
   * 创建布尔设置属性。
   *
   * @param name 设置键
   * @return 设置属性
   */
  public static Setting<Boolean> forBoolean(String name) {
    return new Setting<>(name, value -> {
      if ("true".equals(value)) {
        return Boolean.TRUE;
      }
      if ("false".equals(value)) {
        return Boolean.FALSE;
      }
      throw new IllegalStateException("Unsupported boolean setting value: " + value);
    });
  }

  /**
   * 创建整数设置属性。
   *
   * @param name 设置键
   * @return 设置属性
   */
  public static Setting<Integer> forInteger(String name) {
    return forNumber(name, Integer.class);
  }

  /**
   * 创建数值设置属性。
   *
   * @param name 设置键
   * @param type 数值类型
   * @param <N> 数值类型
   * @return 设置属性
   */
  public static <N extends Number> Setting<N> forNumber(String name, Class<N> type) {
    Assert.notNull(type, "type is required");
    return new Setting<>(name, value -> NumberUtils.parseNumber(value, type));
  }

  /**
   * 创建枚举设置属性，使用枚举选项的持久化值进行转换。
   *
   * @param name 设置键
   * @param type 枚举类型
   * @param <E> 枚举类型
   * @return 设置属性
   */
  public static <E extends Enum<E> & SettingEnumerable<String>> Setting<E> forEnumeration(String name, Class<E> type) {
    Assert.notNull(type, "type is required");
    return new Setting<>(name, value -> {
      for (E candidate : type.getEnumConstants()) {
        if (candidate.getValue().equals(value)) {
          return candidate;
        }
      }
      throw new IllegalStateException("Unsupported setting value: " + value);
    });
  }

  /**
   * 获取设置键。
   *
   * @return 主设置键
   */
  public String id() {
    return id;
  }

  /**
   * 从指定的设置值提供者读取并转换必需属性。
   *
   * @param valueProvider 设置值提供者
   * @return 转换后的非空设置值
   * @throws IllegalStateException 设置未配置时抛出
   */
  public T required(SettingValueProvider valueProvider) {
    T value = get(valueProvider);
    if (value == null) {
      throw new IllegalStateException("缺少设置: " + id);
    }
    return value;
  }

  /**
   * 从指定的设置值读取并转换属性。
   *
   * @param valueProvider 设置值提供者
   * @return 转换后的设置值；未设置时返回 {@code null}
   */
  public @Nullable T get(SettingValueProvider valueProvider) {
    String value = valueProvider.getSettingValue(id);
    return value == null ? null : converter.apply(value);
  }

  /**
   * 从指定的设置值读取并转换属性。
   *
   * @param valueProvider 设置值提供者
   * @return 转换后的设置值；未设置时返回 {@code null}
   */
  public Optional<T> optional(SettingValueProvider valueProvider) {
    return Optional.ofNullable(get(valueProvider));
  }

}
