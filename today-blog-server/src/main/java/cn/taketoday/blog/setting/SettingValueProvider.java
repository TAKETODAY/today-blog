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

import java.util.function.Function;

/**
 * 当前生效设置明文值的读取接口，隔离设置属性与具体设置服务的实现。
 *
 * <p>敏感设置在返回前已经完成解密。调用方必须将返回的敏感值限制在必要的内部处理范围内，
 * 不得直接暴露给客户端或写入日志。</p>
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/20
 */
@FunctionalInterface
public interface SettingValueProvider {

  /**
   * 按设置键读取当前生效的明文值。
   *
   * @param id 设置键
   * @return 当前生效的明文值；未设置时返回 {@code null}
   */
  @Nullable
  String getSettingValue(String id);

  /**
   * 在一次配置读取中使用同一批生效值。可变的设置源需要在读取期间阻止并发更新。
   */
  default <T> @Nullable T readConsistently(Function<SettingValueProvider, @Nullable T> reader) {
    return reader.apply(this);
  }

}
