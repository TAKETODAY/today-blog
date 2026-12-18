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

package cn.taketoday.blog.service;

import java.util.Map;
import java.util.Objects;

import cn.taketoday.blog.event.BloggerLoginEvent;
import cn.taketoday.blog.mail.MailService;
import infra.context.event.EventListener;
import infra.stereotype.Component;
import infra.util.StringUtils;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

/**
 * 监听博主登录成功事件，将登录提醒加入邮件队列。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/11
 */
@Component
@CustomLog
@RequiredArgsConstructor
public class LoginMailListener {

  private final MailService mailService;

  @EventListener
  public void onBloggerLogin(BloggerLoginEvent event) {
    String email = event.getEmail();
    if (!StringUtils.hasText(email)) {
      return;
    }
    try {
      mailService.sendTemplateMail(email, "博客后台登录提醒", Map.of(
              "method", event.getMethod(), "loginTime", event.getLoginTime().toString(),
              "ip", Objects.toString(event.getIpAddress(), ""),
              "userAgent", Objects.toString(event.getUserAgent(), "")), "mail/login.ftl");
    }
    catch (RuntimeException ex) {
      log.warn("登录提醒邮件入队失败", ex);
    }
  }
}
