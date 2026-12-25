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

package cn.taketoday.blog.web.console;

import org.junit.jupiter.api.Test;

import cn.taketoday.blog.model.Attachment;
import cn.taketoday.blog.service.AttachmentService;
import cn.taketoday.blog.setting.SettingService;
import cn.taketoday.blog.web.security.SessionAuthentication;
import infra.web.multipart.Part;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 验证上传响应动态读取站点 CDN 配置。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/01
 */
class AttachmentHttpHandlerTests {

  @Test
  void usesCurrentSiteCdnForEveryUpload() {
    var service = mock(AttachmentService.class);
    var settings = mock(SettingService.class);
    var part = mock(Part.class);
    var attachment = new Attachment();
    String uri = "/upload/photo.png";
    attachment.setUri(uri);
    when(service.upload(part, null)).thenReturn(attachment);
    var handler = new AttachmentHttpHandler(service, settings);
    var session = mock(SessionAuthentication.class);

    when(settings.getSettingValue("site.cdn")).thenReturn(null, "https://cdn.example.com", "https://next.example.com", " ");

    assertThat(handler.upload(part, session)).isEqualTo(new AttachmentHttpHandler.UploadReturnValue(uri, uri));
    assertThat(handler.upload(part, session)).isEqualTo(new AttachmentHttpHandler.UploadReturnValue(uri, "https://cdn.example.com" + uri));
    assertThat(handler.upload(part, session)).isEqualTo(new AttachmentHttpHandler.UploadReturnValue(uri, "https://next.example.com" + uri));
    assertThat(handler.upload(part, session)).isEqualTo(new AttachmentHttpHandler.UploadReturnValue(uri, uri));
  }

}
