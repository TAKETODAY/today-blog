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

import java.util.Set;

import cn.taketoday.blog.problem.ProblemException;

/**
 * 设置项的业务校验策略。
 * 单项校验检查值本身；跨项校验在写入前检查应用本次变更后的配置。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/17
 */
public interface SettingPolicy {

  /**
   * 校验单个设置项的默认值或待保存值。实现只需处理自己负责的设置键。
   * 待保存值可能是敏感值，不应写入日志或异常消息。
   *
   * @param name 设置键
   * @param value 要校验的值，可以为 {@code null}
   * @throws ProblemException 如果值不满足业务约束
   * @implSpec 默认不执行校验。
   */
  default void validateValue(String name, @Nullable String value) {
  }

  /**
   * 校验本次变更涉及的跨项约束。
   * 可以通过 {@code proposed} 读取未变更的关联设置；敏感设置只提供是否已配置的状态。
   *
   * @param names 本次提交涉及的设置键，包括普通设置和敏感设置
   * @param proposed 应用本次变更后、写入前的设置快照
   * @throws ProblemException 如果变更后的配置不满足业务约束
   * @implSpec 默认不执行校验。
   */
  default void validateChanges(Set<String> names, Values proposed) {
  }

  /**
   * 跨项校验使用的只读设置视图，反映本次变更生效后的值和状态。
   */
  interface Values {

    /**
     * 读取普通设置的值。
     *
     * @param name 设置键
     * @return 设置值；键不存在、值为 {@code null} 或属于敏感设置时返回 {@code null}
     */
    @Nullable
    String get(String name);

    /**
     * 判断敏感设置在本次变更生效后是否已配置。
     *
     * @param name 敏感设置的键
     * @return 已配置时返回 {@code true}；未配置、本次清除或不是敏感设置时返回 {@code false}
     */
    boolean configured(String name);
  }
}
