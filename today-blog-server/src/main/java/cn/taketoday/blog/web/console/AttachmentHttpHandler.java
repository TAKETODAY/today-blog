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

import org.jspecify.annotations.Nullable;

import java.util.UUID;
import java.util.regex.Pattern;

import cn.taketoday.blog.log.Logging;
import cn.taketoday.blog.model.Attachment;
import cn.taketoday.blog.model.form.AttachmentForm;
import cn.taketoday.blog.problem.ProblemException;
import cn.taketoday.blog.service.AttachmentService;
import cn.taketoday.blog.service.ContentProblems;
import cn.taketoday.blog.setting.SettingService;
import cn.taketoday.blog.web.Pageable;
import cn.taketoday.blog.web.Pagination;
import cn.taketoday.blog.web.interceptor.AllowsApiKey;
import cn.taketoday.blog.web.interceptor.RequiresBlogger;
import cn.taketoday.blog.web.security.APIKeyAuthentication;
import cn.taketoday.blog.web.security.Authentication;
import infra.http.HttpStatus;
import infra.persistence.Page;
import infra.web.annotation.DELETE;
import infra.web.annotation.GET;
import infra.web.annotation.POST;
import infra.web.annotation.PUT;
import infra.web.annotation.PathVariable;
import infra.web.annotation.PutMapping;
import infra.web.annotation.RequestBody;
import infra.web.annotation.RequestMapping;
import infra.web.annotation.ResponseStatus;
import infra.web.annotation.RestController;
import infra.web.multipart.Part;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

import static cn.taketoday.blog.model.enums.ApiKeyScope.ATTACHMENT_READ;
import static cn.taketoday.blog.model.enums.ApiKeyScope.ATTACHMENT_UPLOAD;

/**
 * 附件管理 HTTP 处理器
 * <p>
 * 提供附件的上传、查询、更新、删除以及同步到阿里云 OSS 等功能。
 * 所有接口均需要博主权限 ({@link RequiresBlogger})。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 2019-03-28 19:58
 */
@CustomLog
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/console/attachments")
@RequiresBlogger
class AttachmentHttpHandler {

  private static final Pattern FILE_EXTENSION = Pattern.compile("\\.[A-Za-z0-9]{1,16}$");

  private final AttachmentService attachmentService;

  private final SettingService settingService;

  /**
   * 分页查询附件列表
   *
   * @param form 附件查询表单，包含筛选条件
   * @param pageable 分页参数，包含页码和每页大小
   * @return 附件分页数据
   */
  @GET
  @AllowsApiKey(ATTACHMENT_READ)
  public Pagination<Attachment> filter(AttachmentForm form, Pageable pageable) {
    Page<Attachment> page = attachmentService.filter(form, pageable);
    return Pagination.from(page);
  }

  /**
   * 上传文件
   */
  @POST
  @AllowsApiKey(ATTACHMENT_UPLOAD)
  @ResponseStatus(HttpStatus.CREATED)
  @Logging(title = "上传附件", content = "文件名: [#{#file.originalFilename}]")
  public UploadReturnValue upload(Part file, Authentication authentication) {
    // An upload-only key must not be able to overwrite an existing attachment by name.
    String name = authentication instanceof APIKeyAuthentication ? uniqueFileName(file.getOriginalFilename()) : null;
    Attachment attachment = attachmentService.upload(file, name);
    String uri = attachment.getUri();
    String cdnHostPrefix = settingService.getSettingValue("site.cdn");
    return new UploadReturnValue(uri, cdnHostPrefix == null || cdnHostPrefix.isBlank() ? uri : cdnHostPrefix + uri);
  }

  private static String uniqueFileName(@Nullable String originalName) {
    String name = UUID.randomUUID().toString();
    if (originalName != null) {
      var extension = FILE_EXTENSION.matcher(originalName);
      if (extension.find()) {
        return name + extension.group();
      }
    }
    return name;
  }

  public record UploadReturnValue(String uri, String cdnURL) {
  }

  @GET("/{id}")
  @AllowsApiKey(ATTACHMENT_READ)
  public Attachment obtainById(@PathVariable long id) {
    Attachment attachment = attachmentService.getById(id);
    ProblemException.notNull(attachment, ContentProblems.ATTACHMENT_NOT_FOUND);
    return attachment;
  }

  @PUT("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Logging(title = "更新附件", content = "更新附件:[#{#attachment.name}] 地址:[#{#attachment.uri}]")
  public void put(@RequestBody Attachment attachment, @PathVariable long id) {
    attachment.setId(id);
    attachmentService.updateById(attachment);
  }

  @DELETE("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Logging(title = "删除附件", content = "删除ID为: [#{#id}]的附件")
  public void delete(@PathVariable long id) {
    Attachment attachment = attachmentService.removeById(id);
    if (attachment != null && log.isInfoEnabled()) {
      log.info("删除附件 [{}] 成功!", attachment.getName());
    }
  }

  /**
   * Upload aliyun
   */
  @PutMapping("/{id}/sync-aliyun")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Logging(title = "同步附件到阿里云", content = "ID为: [#{#id}]")
  public void syncToAliyun(long id) {
    attachmentService.uploadOSS(id);
  }

  @PutMapping("/{id}/delete-aliyun")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Logging(title = "删除阿里云附件", content = "ID为: [#{#id}]")
  public void deleteAliyun(long id) {
    attachmentService.deleteOSS(id);
  }

}
