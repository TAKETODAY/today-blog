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
import java.util.function.Function;

/**
 * 可复用的设置属性定义，集中声明设置键和类型转换规则。
 *
 * @param <T> 设置值类型
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/19
 */
public final class SettingProperty<T> {

  private final String name;

  private final Function<String, T> converter;

  private SettingProperty(String name, Function<String, T> converter) {
    this.name = Objects.requireNonNull(name);
    this.converter = Objects.requireNonNull(converter);
  }

  /**
   * 创建字符串设置属性。
   *
   * @param name 设置键
   * @return 设置属性
   */
  public static SettingProperty<String> string(String name) {
    return new SettingProperty<>(name, Function.identity());
  }

  /**
   * 创建整数设置属性。
   *
   * @param name 设置键
   * @return 设置属性
   */
  public static SettingProperty<Integer> integer(String name) {
    return new SettingProperty<>(name, Integer::valueOf);
  }

  /**
   * 获取设置键。
   *
   * @return 主设置键
   */
  public String name() {
    return name;
  }

  /**
   * 从设置服务获取当前值。
   *
   * @param settings 设置服务
   * @return 转换后的设置值；未设置时返回 {@code null}
   */
  public @Nullable T get(SettingService settings) {
    return get(settings::getSettingValue);
  }

  /**
   * 从指定的设置值读取并转换属性。
   *
   * @param values 设置值读取器
   * @return 转换后的设置值；未设置时返回 {@code null}
   */
  public @Nullable T get(Function<String, @Nullable String> values) {
    String value = values.apply(name);
    return value == null ? null : converter.apply(value);
  }

}
