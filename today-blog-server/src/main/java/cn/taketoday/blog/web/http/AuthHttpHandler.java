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

package cn.taketoday.blog.web.http;

import org.jspecify.annotations.NullUnmarked;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.concurrent.TimeUnit;

import cn.taketoday.blog.config.BloggerIdentityResolver;
import cn.taketoday.blog.config.LoginSessions;
import cn.taketoday.blog.model.Blogger;
import cn.taketoday.blog.problem.CommonProblems;
import cn.taketoday.blog.problem.ProblemException;
import cn.taketoday.blog.service.AccountProblems;
import cn.taketoday.blog.service.AttachmentService;
import cn.taketoday.blog.service.BloggerService;
import cn.taketoday.blog.util.HashUtils;
import cn.taketoday.blog.util.PasswordEncoder;
import cn.taketoday.blog.web.interceptor.RequestLimit;
import infra.http.HttpHeaders;
import infra.http.HttpStatus;
import infra.http.MediaType;
import infra.http.ResponseEntity;
import infra.session.Session;
import infra.web.ServerHttpExchange;
import infra.web.annotation.DELETE;
import infra.web.annotation.GET;
import infra.web.annotation.POST;
import infra.web.annotation.PUT;
import infra.web.annotation.RequestBody;
import infra.web.annotation.RequestMapping;
import infra.web.annotation.ResponseStatus;
import infra.web.annotation.RestController;
import infra.web.multipart.Part;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;

/**
 * 博主的密码登录和账号设置。
 * <p>登录成功后建立浏览器会话，账号资料、密码、邮箱和头像只能通过浏览器会话修改，
 * API Key 不具备这些管理权限。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 2018-09-15 20:27
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/auth")
class AuthHttpHandler {

  private final BloggerService bloggers;

  private final LoginSessions sessions;

  private final BloggerIdentityResolver identities;

  private final PasswordEncoder passwords;

  private final AttachmentService attachments;

  /**
   * 查询当前请求认证身份对应的博主账号，支持浏览器会话及 API Key。
   *
   * @param exchange 当前 HTTP 请求上下文
   * @return 当前博主资料；未登录时返回 204
   */
  @GET
  public ResponseEntity<?> currentAccount(ServerHttpExchange exchange) {
    exchange.setHeader(HttpHeaders.CACHE_CONTROL, HttpHeaders.NO_STORE);
    Blogger blogger = identities.getLoggedInBlogger(exchange);
    if (blogger != null && blogger.getId() != null) {
      return ResponseEntity.ok(BloggerSessionView.from(blogger));
    }
    return ResponseEntity.noContent().build();
  }

  /**
   * 注销当前浏览器会话。
   *
   * @param session 当前浏览器会话
   * @param exchange 当前 HTTP 请求上下文
   */
  @DELETE
  public void logout(Session session, ServerHttpExchange exchange) {
    exchange.setHeader(HttpHeaders.CACHE_CONTROL, HttpHeaders.NO_STORE);
    session.invalidate();
  }

  /**
   * 使用博主邮箱和密码登录，建立新的浏览器认证会话并发布登录成功事件。
   *
   * @param form 登录邮箱和密码
   * @param exchange 当前 HTTP 请求上下文
   * @return 登录成功后的博主会话视图
   */
  @POST(params = "v2", consumes = MediaType.APPLICATION_JSON_VALUE)
  @RequestLimit(count = 5, unit = TimeUnit.MINUTES, authentication = true)
  public BloggerSessionView login(@Valid @RequestBody Credentials form, ServerHttpExchange exchange) {
    exchange.setHeader(HttpHeaders.CACHE_CONTROL, HttpHeaders.NO_STORE);
    Blogger account = bloggers.activeAccount();
    if (account == null || !passwords.matches(form.password, account.getPasswd()) || !form.email.equalsIgnoreCase(account.getEmail())) {
      throw new ProblemException(CommonProblems.INVALID_CREDENTIALS);
    }
    sessions.signInBlogger(exchange, "password", account.getEmail());
    return BloggerSessionView.from(account);
  }

  /**
   * 更新当前博主的名称和个人介绍。
   *
   * @param form 待保存的个人资料
   * @param exchange 已登录博主的浏览器请求上下文
   * @return 更新后的博主会话视图
   */
  @PUT(consumes = MediaType.APPLICATION_JSON_VALUE)
  public BloggerSessionView profile(@Valid @RequestBody Profile form, ServerHttpExchange exchange) {
    Blogger account = account(exchange);
    Blogger update = new Blogger(account.getId());
    update.setName(form.name);
    update.setIntroduce(form.introduce);
    bloggers.updateAccount(update);
    account.setName(form.name);
    account.setIntroduce(form.introduce);
    return BloggerSessionView.from(account);
  }

  /**
   * 确认新密码与确认密码一致，校验旧密码后保存新密码的编码值。
   *
   * @param form 旧密码、新密码和确认密码
   * @param exchange 已登录博主的浏览器请求上下文
   */
  @PUT(params = "password", consumes = MediaType.APPLICATION_JSON_VALUE)
  @RequestLimit(count = 5, unit = TimeUnit.MINUTES, authentication = true)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void changePassword(@Valid @RequestBody PasswordChange form, ServerHttpExchange exchange) {
    Blogger account = account(exchange);
    if (!Objects.equals(form.newPassword, form.confirmNewPassword)) {
      throw new ProblemException(AccountProblems.PASSWORD_MISMATCH);
    }
    confirmPassword(account, form.oldPassword);
    Blogger update = new Blogger(account.getId());
    update.setPasswd(passwords.encode(form.newPassword));
    bloggers.updateAccount(update);
  }

  /**
   * 校验当前密码后修改博主邮箱。
   *
   * @param form 新邮箱和当前密码
   * @param exchange 已登录博主的浏览器请求上下文
   * @return 更新后的博主会话视图
   */
  @PUT(params = "email-mobile-phone", consumes = MediaType.APPLICATION_JSON_VALUE)
  @RequestLimit(count = 5, unit = TimeUnit.MINUTES, authentication = true)
  public BloggerSessionView changeEmail(@Valid @RequestBody EmailChange form, ServerHttpExchange exchange) {
    Blogger account = account(exchange);
    confirmPassword(account, form.password);
    Blogger update = new Blogger(account.getId());
    update.setEmail(form.email);
    bloggers.updateAccount(update);
    account.setEmail(form.email);
    return BloggerSessionView.from(account);
  }

  /**
   * 上传并更新博主头像。
   *
   * @param avatar 待上传的头像文件
   * @param exchange 已登录博主的浏览器请求上下文
   * @return 更新后的博主会话视图
   */
  @PUT(params = "avatar")
  @RequestLimit(count = 5, unit = TimeUnit.MINUTES, authentication = true)
  public BloggerSessionView changeAvatar(Part avatar, ServerHttpExchange exchange) {
    Blogger account = account(exchange);
    var attachment = attachments.upload(avatar, HashUtils.getRandomHashString(16) + avatar.getOriginalFilename());
    Blogger update = new Blogger(account.getId());
    update.setImage(attachment.getUri());
    bloggers.updateAccount(update);
    account.setImage(attachment.getUri());
    return BloggerSessionView.from(account);
  }

  private Blogger account(ServerHttpExchange exchange) {
    if (identities.usesApiKey(exchange)) {
      throw new ProblemException(CommonProblems.AUTH_REQUIRED);
    }
    Blogger blogger = identities.getLoggedInBlogger(exchange);
    if (blogger == null || blogger.getId() == null) {
      throw new ProblemException(CommonProblems.AUTH_REQUIRED);
    }
    return blogger;
  }

  private void confirmPassword(Blogger account, String password) {
    if (!passwords.matches(password, account.getPasswd())) {
      throw new ProblemException(AccountProblems.PASSWORD_INVALID);
    }
  }

  /**
   * 密码登录请求。
   *
   * @param email 博主邮箱
   * @param password 博主密码
   */
  @NullUnmarked
  record Credentials(@NotBlank @Size(max = 255) String email, @NotBlank @Size(max = 256) String password) {
  }

  /**
   * 博主个人资料更新请求。
   *
   * @param name 博主名称
   * @param introduce 博主个人介绍
   */
  @NullUnmarked
  record Profile(@NotBlank @Size(max = 255) String name, @Nullable @Size(max = 255) String introduce) {
  }

  /**
   * 修改密码请求。
   *
   * @param oldPassword 当前密码
   * @param newPassword 新密码
   * @param confirmNewPassword 新密码确认值
   */
  @NullUnmarked
  record PasswordChange(@NotBlank @Size(max = 256) String oldPassword,
          @NotBlank @Size(min = 8, max = 48) String newPassword, @NotBlank String confirmNewPassword) {
  }

  /**
   * 修改邮箱请求。
   *
   * @param email 新邮箱
   * @param password 当前密码
   */
  @NullUnmarked
  record EmailChange(@NotBlank @Email @Size(max = 255) String email, @NotBlank @Size(max = 256) String password) {
  }
}
