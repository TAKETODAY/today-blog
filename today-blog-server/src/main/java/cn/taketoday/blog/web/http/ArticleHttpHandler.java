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

import com.vladsch.flexmark.html2md.converter.FlexmarkHtmlConverter;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import cn.taketoday.blog.model.Article;
import cn.taketoday.blog.model.ArticleItem;
import cn.taketoday.blog.model.Label;
import cn.taketoday.blog.model.enums.PostStatus;
import cn.taketoday.blog.problem.ProblemException;
import cn.taketoday.blog.service.ArticleProblems;
import cn.taketoday.blog.service.ArticleService;
import cn.taketoday.blog.service.LabelService;
import cn.taketoday.blog.util.StringUtils;
import cn.taketoday.blog.web.Pageable;
import cn.taketoday.blog.web.Pagination;
import cn.taketoday.blog.web.interceptor.ArticleFilterInterceptor;
import cn.taketoday.blog.web.interceptor.RequestLimit;
import cn.taketoday.blog.web.security.AuthenticationResolver;
import infra.persistence.Page;
import infra.web.HttpExchangeHolder;
import infra.web.ServerHttpExchange;
import infra.web.annotation.GET;
import infra.web.annotation.Interceptor;
import infra.web.annotation.PATCH;
import infra.web.annotation.PathVariable;
import infra.web.annotation.RequestHeader;
import infra.web.annotation.RequestMapping;
import infra.web.annotation.RequestParam;
import infra.web.annotation.RestController;
import lombok.RequiredArgsConstructor;

import static cn.taketoday.blog.util.BlogUtils.stripAllXss;

/**
 * 公共页面文章接口
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 2018-10-21 17:33
 */
@RestController
@RequiredArgsConstructor
@Interceptor(ArticleFilterInterceptor.class)
@RequestMapping("/api/articles")
class ArticleHttpHandler {

  private static final FlexmarkHtmlConverter HTML_TO_MARKDOWN = FlexmarkHtmlConverter.builder().build();

  private final LabelService labelService;

  private final ArticleService articleService;

  private final AuthenticationResolver sessionResolver;

  /**
   * 获取主页文章列表
   *
   * <pre>
   * {
   *   "total": 4759,
   *   "current":1,
   *   "data": [{
   *
   *   }],
   *   "pages":476,
   *   "size":10,
   * }
   * </pre>
   */
  @GET
  public Pagination<ArticleItem> homeArticles(Pageable pageable) {
    return copyArticleItems(articleService.getHomeArticles(pageable));
  }

  /**
   * 搜索接口
   *
   * @param q 查询
   */
  @GET(params = "q")
  public Pagination<ArticleItem> search(@RequestParam String q, Pageable pageable) {
    return Pagination.from(articleService.search(stripAllXss(q), pageable));
  }

  /**
   * 根据分类获取文章
   *
   * @param category 分类
   * @param pageable 分页
   */
  @GET(params = "category")
  public Pagination<ArticleItem> categories(@RequestParam String category, Pageable pageable) {
    return copyArticleItems(articleService.getArticlesByCategory(category, pageable));
  }

  /**
   * 根据标签获取对应文章
   *
   * @param tag 文章标签
   * @param pageable 分页
   */
  @GET(params = "tag")
  public Pagination<ArticleItem> byTag(@RequestParam String tag, Pageable pageable) {
    Page<ArticleItem> page = articleService.getArticlesByTag(tag, pageable);
    if (page.getTotalRows().intValue() == 0) {
      return Pagination.empty();
    }
    return Pagination.from(page);
  }

  /**
   * 更新 PV
   *
   * @param id 文章ID
   * @param exchange 当前请求
   */
  @RequestLimit(count = 2)
  @PATCH("/{id}/pv") // PATCH /api/articles/1560163530909/pv Referer
  public void updatePageView(@PathVariable("id") Long id,
          @RequestHeader String Referer, ServerHttpExchange exchange) {
    if (!sessionResolver.isAuthenticated(exchange)) {
      articleService.updatePageView(id);
    }
  }

  @GET("/{id}/tags")
  public Set<String> findArticleTags(@PathVariable Long id) {

    // log.debug("Get article id={}'s tags", id);
    return labelService.getByArticleId(id)//
            .stream()
            .map(Label::getName)
            .collect(Collectors.toSet());
  }

  /**
   * 获取受欢迎的文章 API
   */
  @GET(params = "most-popular")
  public List<ArticleItem> mostPopular(Pageable pageable) {
    return articleService.getMostPopularArticles(pageable);
  }

  /**
   * 获取文章详情
   * <pre>{@code
   * {
   *   "pv": 25,
   *   "labels": [],
   *   "content": "",
   *   "cover": null,
   *   "summary": "",
   *   "updateAt": "",
   *   "createAt": "",
   *   "markdown": null,
   *   "category": "未分类",
   *   "id": 1577549633740,
   *   "copyright": "本文为作者原创文章，转载时请务必声明出处并添加指向此页面的链接。",
   *   "title": "动态代理底层原理（Java）",
   *   "uri": "the-principles-of-dynamic-proxy-java"
   * }
   * }</pre>
   *
   * @param key 文章的密码，如果有的话
   * @param uri 文章地址
   * @return 文章详情
   */
  @GET("/{uri}")
  public ArticleDetailView detail(@Nullable String key, @PathVariable String uri) {
    return ArticleDetailView.of(getArticle(key, uri));
  }

  /**
   * 获取文章的 Markdown 正文。
   *
   * <p>请求文章详情时通过 {@code Accept: text/markdown}
   * 选择此响应格式。富文本文章从 HTML 正文转换。</p>
   *
   * @param key 文章的密码，如果有的话
   * @param uri 文章地址
   * @return Markdown 原文或从 HTML 转换生成的 Markdown
   */
  @GET(path = "/{uri}", produces = "text/markdown")
  public @Nullable String markdown(@Nullable String key, @PathVariable String uri) {
    Article article = getArticle(key, uri);
    String markdown = article.getMarkdown();
    String html = article.getContent();
    if (StringUtils.isBlank(markdown) && StringUtils.hasText(html)) {
      return HTML_TO_MARKDOWN.convert(html);
    }
    return markdown;
  }

  private Article getArticle(@Nullable String key, String uri) {
    uri = processURI(uri);
    Article article = articleService.getByURI(uri);
    if (article == null) {
      try {
        article = articleService.getById(Integer.parseInt(uri));
      }
      catch (NumberFormatException ignored) {
      }
      if (article == null) {
        throw ProblemException.of(ArticleProblems.NOT_FOUND);
      }
    }

    if (sessionResolver.hasBrowserSession(HttpExchangeHolder.required())) {
      return article;
    }

    if (article.getStatus() != PostStatus.PUBLISHED) { // 放在控制器层控制
      throw ProblemException.of(ArticleProblems.NOT_ACCESSIBLE);
    }
    if (article.needPassword()) {
      if (key == null) {
        throw ArticleProblems.PASSWORD_REQUIRED.toException();
      }
      if (!key.equals(article.getPassword())) {
        throw ArticleProblems.PASSWORD_INVALID.toException();
      }
    }
    return article;
  }

  private static String processURI(String uri) {
    int idx = uri.indexOf("&");
    if (idx > -1) {
      uri = uri.substring(0, idx);
    }
    return uri;
  }

  /**
   * 复制文章列表项，避免缓存中的对象被请求拦截器修改。
   *
   * <p>首页和分类列表可能来自缓存，{@link ArticleFilterInterceptor} 会对匿名请求中的密码文章
   * 脱敏。如果直接复用缓存对象，匿名请求会污染后续请求的列表数据。</p>
   *
   * @param page 缓存或查询得到的文章分页结果
   * @return 与原分页信息一致、但列表项相互独立的结果
   */
  private static Pagination<ArticleItem> copyArticleItems(Page<ArticleItem> page) {
    return Pagination.from(page.mapRows(ArticleItem::new));
  }

  /**
   * 文章详情的公开响应，只包含允许对外输出的字段。
   */
  public record ArticleDetailView(Long id, String cover, String title, Integer pv, PostStatus status,
          Instant pinnedAt, String summary, String content, String markdown, String uri,
          String category, String copyright, Set<Label> labels, Instant createAt, Instant updateAt) {

    static ArticleDetailView of(Article article) {
      return new ArticleDetailView(article.getId(), article.getCover(), article.getTitle(),
              article.getPv(), article.getStatus(), article.getPinnedAt(), article.getSummary(),
              article.getContent(), article.getMarkdown(), article.getUri(), article.getCategory(),
              article.getCopyright(), article.getLabels(), article.getCreateAt(), article.getUpdateAt());
    }
  }

}
