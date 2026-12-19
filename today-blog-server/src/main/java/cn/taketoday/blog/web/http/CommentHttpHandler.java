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

package cn.taketoday.blog.web.http;

import org.jspecify.annotations.NullUnmarked;
import org.jspecify.annotations.Nullable;

import java.util.List;

import cn.taketoday.blog.config.CommentConfig;
import cn.taketoday.blog.log.Logging;
import cn.taketoday.blog.model.Article;
import cn.taketoday.blog.model.Comment;
import cn.taketoday.blog.model.CommentItem;
import cn.taketoday.blog.model.enums.CommentStatus;
import cn.taketoday.blog.problem.ProblemException;
import cn.taketoday.blog.service.ArticleService;
import cn.taketoday.blog.service.CommentService;
import cn.taketoday.blog.service.ContentProblems;
import cn.taketoday.blog.util.StringUtils;
import cn.taketoday.blog.web.interceptor.RequestLimit;
import cn.taketoday.blog.web.security.Authentication;
import cn.taketoday.blog.web.security.SessionAuthentication;
import infra.http.HttpStatus;
import infra.http.uri.UriBuilder;
import infra.http.uri.UriComponents;
import infra.http.uri.UriComponentsBuilder;
import infra.validation.annotation.Validated;
import infra.web.annotation.GET;
import infra.web.annotation.POST;
import infra.web.annotation.RequestBody;
import infra.web.annotation.RequestMapping;
import infra.web.annotation.ResponseStatus;
import infra.web.annotation.RestController;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

/**
 * 评论 HTTP 处理器
 * <p>
 * 处理与博客评论相关的 RESTful API 请求，包括创建、查询、更新状态和删除评论等操作。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 2018-10-22 20:38
 */
@RestController
@RequestMapping("/api/comments")
class CommentHttpHandler {

  private final CommentConfig commentConfig;

  private final CommentService commentService;

  private final ArticleService articleService;

  public CommentHttpHandler(CommentConfig commentConfig, CommentService commentService,
          ArticleService articleService) {
    this.commentConfig = commentConfig;
    this.commentService = commentService;
    this.articleService = articleService;
  }

  @NullUnmarked
  static class CommentFrom {

    @NotEmpty(message = "{validation.comment.required}")
    public String content;

    @NotNull
    public Long articleId;

    public @Nullable Long commentId;

    /**
     * 评论者的邮箱
     */
    @Email
    public String email;

    /**
     * 评论者的昵称/名字
     */
    @NotEmpty(message = "{validation.name.required}")
    public String commenter;

    /**
     * 评论者的网站地址
     */
    public @Nullable String commenterSite;

  }

  /**
   * 评论文章
   * <p>
   * 十秒钟评论一次
   *
   * @param authentication 登录用户信息
   * @param from 评论表单
   */
  @POST
  @RequestLimit(timeout = 10)
  @ResponseStatus(HttpStatus.CREATED)
  @Logging(title = "用户评论", content = "用户：[#{#from.commenter}] " +
          "评论了文章:[#{@articleService.getById(#from.articleId)?.title}] 回复了:[#{#from.commentId}]")
  public void create(Authentication authentication, @RequestBody @Validated CommentFrom from) {
    Article article = articleService.obtainById(from.articleId);

    Comment comment = new Comment();
    comment.setContent(from.content);
    comment.setParentId(from.commentId);
    comment.setArticleId(from.articleId);
    comment.setArticleTitle(article.getTitle());

    comment.setEmail(from.email);
    comment.setCommenter(from.commenter);
    if (StringUtils.hasText(from.commenterSite)) {
      UriComponents uriComponents = UriComponentsBuilder.forURIString(from.commenterSite).build();
      String host = uriComponents.getHost();
      if (StringUtils.hasText(host)) {
        UriComponents commenterSite = UriBuilder.forUriComponents()
                .scheme(uriComponents.getScheme() == null ? "https" : uriComponents.getScheme())
                .host(host).build();

        comment.setCommenterSite(commenterSite.toUriString());
      }
    }

    if (authentication instanceof SessionAuthentication) {
      comment.setStatus(CommentStatus.CHECKED);
    }
    else {
      // check comment length
      if (comment.getContent().length() >= commentConfig.getContentLength()) {
        throw new ProblemException(ContentProblems.COMMENT_TOO_LONG, commentConfig.getContentLength());
      }
      if (commentConfig.isCheck()) {
        // 检查是否需要审核
        comment.setStatus(CommentStatus.CHECKING);
      }
      else {
        comment.setStatus(CommentStatus.CHECKED);
      }
    }

    // comment.setContent(BlogUtils.stripXss(comment.getContent()));

    commentService.persist(comment);
  }

  /**
   * @since 3.2
   */
  @RequestLimit
  @GET(params = "articleId")
  public List<CommentItem> getArticleComments(long articleId) {
    return commentService.fetchByArticleId(articleId);
  }

}
