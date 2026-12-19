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

/**
 * 博客设置的定义加载、值校验、持久化、缓存及 Bean 属性绑定。
 * 合并模块声明的默认值与数据库中的设置值，并提供敏感设置的安全读写支持。
 */
@NullMarked
package cn.taketoday.blog.setting;

import org.jspecify.annotations.NullMarked;
