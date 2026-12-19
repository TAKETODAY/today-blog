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
 * along with this program.  If not, see [https://www.gnu.org/licenses/]
 */

package cn.taketoday.blog.passkey;

import cn.taketoday.blog.problem.Problem;
import infra.http.HttpStatus;

/**
 * Passkey 登录失败统一返回认证错误，管理错误仅向已认证博主公开。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/08
 */
enum PasskeyProblems implements Problem {

  INVALID_SETTINGS("passkey.invalid_settings", HttpStatus.BAD_REQUEST),
  VERIFICATION_FAILED("passkey.verification_failed", HttpStatus.BAD_REQUEST),
  PASSWORD_REQUIRED("passkey.recovery_password_required", HttpStatus.CONFLICT),
  ALREADY_REGISTERED("passkey.already_registered", HttpStatus.CONFLICT);

  private final String code;

  private final HttpStatus status;

  PasskeyProblems(String code, HttpStatus status) {
    this.code = code;
    this.status = status;
  }

  @Override
  public String code() {
    return code;
  }

  @Override
  public HttpStatus status() {
    return status;
  }
}
