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

import java.time.Instant;

import cn.taketoday.blog.log.Logging;
import cn.taketoday.blog.model.Comment;
import cn.taketoday.blog.model.enums.CommentStatus;
import cn.taketoday.blog.model.form.CommentConditionForm;
import cn.taketoday.blog.problem.CommonProblems;
import cn.taketoday.blog.problem.ProblemException;
import cn.taketoday.blog.service.CommentService;
import cn.taketoday.blog.web.Pageable;
import cn.taketoday.blog.web.Pagination;
import cn.taketoday.blog.web.interceptor.AllowsApiKey;
import cn.taketoday.blog.web.interceptor.RequiresBlogger;
import cn.taketoday.blog.web.security.APIKeyAuthentication;
import cn.taketoday.blog.web.security.Authentication;
import infra.web.annotation.DELETE;
import infra.web.annotation.GET;
import infra.web.annotation.PUT;
import infra.web.annotation.PathVariable;
import infra.web.annotation.RequestBody;
import infra.web.annotation.RequestMapping;
import infra.web.annotation.RequestParam;
import infra.web.annotation.RestController;
import lombok.RequiredArgsConstructor;

import static cn.taketoday.blog.model.enums.ApiKeyScope.COMMENT_MODERATE;
import static cn.taketoday.blog.model.enums.ApiKeyScope.COMMENT_READ;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 3.2 2025/3/5 22:29
 */
@RequiresBlogger
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/console/comments")
class CommentConsoleHttpHandler {

  private final CommentService commentService;

  /**
   * 后台评论列表
   */
  @GET
  @AllowsApiKey(COMMENT_READ)
  public Pagination<?> listComments(CommentConditionForm form, Pageable pageable, Authentication authentication) {
    if (!(authentication instanceof APIKeyAuthentication)) {
      return commentService.pagination(form, pageable);
    }
    if (form.getEmail() != null || form.getCommenterSite() != null) {
      throw new ProblemException(CommonProblems.ACCESS_DENIED);
    }
    Pagination<Comment> page = commentService.pagination(form, pageable);
    return new Pagination<>(page.getPages(), page.getTotal(), page.getSize(), page.getCurrent(),
            page.getData().stream().map(ModerationComment::from).toList());
  }

  record ModerationComment(Long id, String content, CommentStatus status, Long articleId, String articleTitle,
          String commenter, Instant createAt) {

    static ModerationComment from(Comment comment) {
      return new ModerationComment(comment.getId(), comment.getContent(), comment.getStatus(), comment.getArticleId(),
              comment.getArticleTitle(), comment.getCommenter(), comment.getCreateAt());
    }
  }

  /**
   * 更新评论
   */
  @PUT("/{id}")
  @Logging(title = "更新评论", content = "更新评论：[#{#id}]")
  public void update(@PathVariable Long id, @RequestBody Comment comment) {
    Comment byId = commentService.obtainById(id);

    comment.setId(id);
    commentService.updateById(comment);
  }

  /**
   * 更新评论状态
   *
   * @since 3.3
   */
  @PUT(path = "/{id}", params = "status")
  @AllowsApiKey(COMMENT_MODERATE)
  @Logging(title = "更新评论状态", content = "更新评论：[#{#id}]状态为：[#{#status}]")
  public void updateStatus(@PathVariable Long id, @RequestParam CommentStatus status) {
    commentService.updateStatusById(status, id);
  }

  @DELETE("/{id}")
  @Logging(title = "删除评论", content = "删除评论：[#{#id}]")
  public void delete(@PathVariable Long id) {
    commentService.delete(id);
  }

}
