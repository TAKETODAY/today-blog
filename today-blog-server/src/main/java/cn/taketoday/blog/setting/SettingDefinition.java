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

/**
 * 模块声明的设置项定义，包含默认值和元数据。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/09
 */
record SettingDefinition(String name, @Nullable String defaultValue, boolean defaultOpen,
        @Nullable String description, SettingValueType valueType, SettingValueRules rules, @Nullable String enumType) {

  Setting initialSetting() {
    Setting setting = new Setting(name, defaultValue);
    setting.setOpen(defaultOpen);
    setting.setDescription(description);
    setting.setValueType(valueType);
    return setting;
  }
}
