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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import cn.taketoday.blog.model.Article;
import cn.taketoday.blog.model.ArticleItem;
import cn.taketoday.blog.model.enums.PostStatus;
import cn.taketoday.blog.web.Pagination;
import cn.taketoday.blog.web.WebAPITest;
import cn.taketoday.blog.web.console.ArticleForm;
import infra.beans.factory.annotation.Autowired;
import infra.cache.CacheManager;
import infra.core.ParameterizedTypeReference;
import infra.http.HttpStatus;
import infra.http.MediaType;
import infra.test.web.mock.assertj.MockMvcTester;
import infra.test.web.mock.client.RestTestClient;
import infra.transaction.annotation.Transactional;

import static infra.session.HeaderSessionIdResolver.HEADER_AUTHENTICATION_INFO;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2023/4/12 17:19
 */
@WebAPITest
class ArticleHttpHandlerTests {

  @Autowired
  private MockMvcTester mvc;

  @Autowired
  private RestTestClient client;

  @BeforeEach
  @AfterEach
  void clearArticleCache(@Autowired CacheManager cacheManager) {
    cacheManager.getCache("Articles").clear();
  }

  @Test
  void uri() {
    String uri = "2024-year-end-summary&g_f=2000000392";
    int idx = uri.indexOf("&");
    if (idx > -1) {
      uri = uri.substring(0, idx);
    }

    assertThat(uri).isEqualTo("2024-year-end-summary");
  }

  @Test
  @Transactional
  public void homeArticles() {
    ArticleForm form = new ArticleForm();
    form.uri = "page";
    form.title = "page";

    createArticle(form);

    mvc.get().uri("/api/articles")
            .queryParam("page", "1")
            .queryParam("size", "1")
            .assertThat().hasStatusOk()
            .hasContentType(MediaType.APPLICATION_JSON)
            .bodyJson()
            .convertTo(new ParameterizedTypeReference<Pagination<ArticleItem>>() { })
            .satisfies(pagination -> {
              assertThat(pagination.getCurrent()).isEqualTo(1);
              assertThat(pagination.getSize()).isEqualTo(1);
              assertThat(pagination.getData()).isNotEmpty().hasSize(1);
              assertThat(pagination.getData().get(0)).extracting("title").isEqualTo("page");
              assertThat(pagination.getData().get(0)).extracting("uri").isEqualTo("page");
            });
  }

  @Test
  @Transactional
  public void detail() {
    ArticleForm form = new ArticleForm();
    form.uri = "test";
    form.title = "test";

    createArticle(form);

    mvc.get().uri("/api/articles/{uri}", form.uri)
            .assertThat().hasStatusOk()
            .hasContentType(MediaType.APPLICATION_JSON)
            .bodyJson()
            .extractingPath("$.uri").isEqualTo(form.uri);
  }

  @Test
  @Transactional
  public void detailAsMarkdown() {
    ArticleForm form = new ArticleForm();
    form.uri = "markdown-test";
    form.title = "Markdown test";
    form.content = "<p>Rendered HTML</p>";
    form.markdown = "# Markdown title\n\nMarkdown content";

    createArticle(form);

    client.get().uri("/api/articles/{uri}", form.uri)
            .accept(new MediaType("text", "markdown"))
            .exchange()
            .expectStatus().isOk()
            .expectHeader().contentType(new MediaType("text", "markdown").withCharset(StandardCharsets.UTF_8))
            .expectBody(String.class)
            .isEqualTo(form.markdown);
  }

  @Test
  @Transactional
  void richTextDetailAsMarkdown() {
    ArticleForm form = new ArticleForm();
    form.uri = "rich-text-markdown-test";
    form.title = "Rich text Markdown test";
    form.content = "<h3>富文本标题</h3><p><strong>正文</strong></p>";
    form.markdown = "";

    createArticle(form);

    client.get().uri("/api/articles/{uri}", form.uri)
            .accept(new MediaType("text", "markdown"))
            .exchange()
            .expectStatus().isOk()
            .expectHeader().contentType(new MediaType("text", "markdown").withCharset(StandardCharsets.UTF_8))
            .expectBody(String.class)
            .value(markdown -> {
              assertThat(markdown).contains("### 富文本标题", "**正文**");
            });
  }

  @Test
  @Transactional
  void passwordProtectedArticleDoesNotMutateCachedArticle() {
    ArticleForm form = new ArticleForm();
    form.uri = "password-protected-detail";
    form.title = "Password protected detail";
    form.status = PostStatus.PUBLISHED;
    form.password = "article-secret";
    form.markdown = "# Protected markdown";

    createArticle(form);

    String route = "/api/articles/{uri}";
    String anonymousSession = "anonymous-article-detail";

    var bloggerResponse = mvc.get().uri(route, form.uri)
            .assertThat().hasStatusOk()
            .bodyJson();
    bloggerResponse.doesNotHavePath("$.password");

    mvc.get().uri(route, form.uri)
            .header(HEADER_AUTHENTICATION_INFO, anonymousSession)
            .assertThat().hasStatus(HttpStatus.FORBIDDEN);

    client.get().uri(route, form.uri)
            .header(HEADER_AUTHENTICATION_INFO, anonymousSession)
            .accept(new MediaType("text", "markdown"))
            .exchange()
            .expectStatus().isForbidden();

    var publicResponse = mvc.get().uri(route + "?key={key}", form.uri, form.password)
            .header(HEADER_AUTHENTICATION_INFO, anonymousSession)
            .assertThat().hasStatusOk()
            .bodyJson();
    publicResponse.doesNotHavePath("$.password");
    publicResponse.extractingPath("$.markdown").isEqualTo(form.markdown);

    mvc.get().uri(route, form.uri)
            .header(HEADER_AUTHENTICATION_INFO, anonymousSession)
            .assertThat().hasStatus(HttpStatus.FORBIDDEN);

    client.get().uri(route + "?key={key}", form.uri, form.password)
            .header(HEADER_AUTHENTICATION_INFO, anonymousSession)
            .accept(new MediaType("text", "markdown"))
            .exchange()
            .expectStatus().isOk()
            .expectBody(String.class)
            .isEqualTo(form.markdown);

    client.get().uri(route, form.uri)
            .header(HEADER_AUTHENTICATION_INFO, anonymousSession)
            .accept(new MediaType("text", "markdown"))
            .exchange()
            .expectStatus().isForbidden();
  }

  @Test
  @Transactional
  public void detailNotFound() {
    // 不存在的文章应该返回 404
    mvc.get().uri("/api/articles/{uri}", "non-existent-uri-xxx")
            .assertThat().hasStatus(infra.http.HttpStatus.NOT_FOUND);
  }

  @Test
  void missingArticleReturnsLocalizedProblemDetails() {
    client.get().uri("/api/articles/non-existent-problem-details-test")
            .header("Accept-Language", "en")
            .exchange()
            .expectStatus().isNotFound()
            .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .expectHeader().valueEquals("Content-Language", "en")
            .expectBody()
            .jsonPath("$.code").isEqualTo("article.not_found")
            .jsonPath("$.status").isEqualTo(404)
            .jsonPath("$.detail").isEqualTo("The article does not exist or has been deleted.");
  }

  @Test
  @Transactional
  public void search() {
    ArticleForm form = new ArticleForm();
    form.uri = "search-test";
    form.title = "search-keyword-xyz";

    createArticle(form);

    mvc.get().uri("/api/articles")
            .queryParam("q", "search-keyword-xyz")
            .assertThat().hasStatusOk()
            .hasContentType(MediaType.APPLICATION_JSON)
            .bodyJson()
            .convertTo(new ParameterizedTypeReference<Pagination<ArticleItem>>() { })
            .satisfies(pagination -> {
              assertThat(pagination.getData()).isNotEmpty();
              assertThat(pagination.getData().get(0)).extracting("title").isEqualTo("search-keyword-xyz");
            });
  }

  @Test
  @Transactional
  public void categories() {
    ArticleForm form = new ArticleForm();
    form.uri = "cat-test";
    form.title = "cat test title";
    form.category = "test-category-unique";

    createArticle(form);

    mvc.get().uri("/api/articles")
            .queryParam("category", "test-category-unique")
            .queryParam("page", "1")
            .queryParam("size", "10")
            .assertThat().hasStatusOk()
            .hasContentType(MediaType.APPLICATION_JSON)
            .bodyJson()
            .convertTo(new ParameterizedTypeReference<Pagination<ArticleItem>>() { })
            .satisfies(pagination -> {
              assertThat(pagination.getData()).isNotEmpty();
              assertThat(pagination.getData().get(0)).extracting("title").isEqualTo("cat test title");
            });
  }

  @Test
  @Transactional
  void categoryPaginationCacheIncludesPageSize() {
    String category = "category-page-size-cache";
    createCategoryArticle(category, "category-page-size-cache-1");
    createCategoryArticle(category, "category-page-size-cache-2");

    Pagination<ArticleItem> sizeOne = getCategoryArticles(category, 1);
    Pagination<ArticleItem> sizeTwo = getCategoryArticles(category, 2);

    assertThat(sizeOne.getSize()).isEqualTo(1);
    assertThat(sizeOne.getData()).hasSize(1);
    assertThat(sizeTwo.getSize()).isEqualTo(2);
    assertThat(sizeTwo.getData()).hasSize(2);
  }

  @Test
  @Transactional
  void creatingPublishedArticleInvalidatesCategoryListCache() {
    String category = "category-create-cache";
    createCategoryArticle(category, "category-create-cache-1");

    Pagination<ArticleItem> beforeCreate = getCategoryArticles(category, 10);
    assertThat(beforeCreate.getTotal()).isEqualTo(1);

    createCategoryArticle(category, "category-create-cache-2");

    Pagination<ArticleItem> afterCreate = getCategoryArticles(category, 10);
    assertThat(afterCreate.getTotal()).isEqualTo(2);
    assertThat(afterCreate.getData()).hasSize(2);
  }

  @Test
  @Transactional
  void categoryListFilteringDoesNotMutateCachedItems() {
    String category = "category-filter-cache";
    ArticleForm form = new ArticleForm();
    form.uri = "category-filter-cache";
    form.title = "Protected category article";
    form.category = category;
    form.cover = "/uploads/category-filter-cache.png";
    form.summary = "Original category summary";
    form.password = "category-password";
    createArticle(form);

    Pagination<ArticleItem> bloggerResponse = getCategoryArticles(category, 10);
    assertThat(bloggerResponse.getData()).singleElement().satisfies(item -> {
      assertThat(item.cover).isEqualTo(form.cover);
      assertThat(item.summary).isEqualTo(form.summary);
    });

    String anonymousSession = "anonymous-category-list";
    mvc.get().uri("/api/articles")
            .queryParam("category", category)
            .queryParam("page", "1")
            .queryParam("size", "10")
            .header(HEADER_AUTHENTICATION_INFO, anonymousSession)
            .assertThat()
            .hasStatusOk()
            .bodyJson()
            .convertTo(new ParameterizedTypeReference<Pagination<ArticleItem>>() { })
            .satisfies(pagination -> assertThat(pagination.getData()).singleElement().satisfies(item -> {
              assertThat(item.cover).isNull();
              assertThat(item.summary).isEqualTo("需要密码才能查看");
            }));

    Pagination<ArticleItem> bloggerResponseAgain = getCategoryArticles(category, 10);
    assertThat(bloggerResponseAgain.getData()).singleElement().satisfies(item -> {
      assertThat(item.cover).isEqualTo(form.cover);
      assertThat(item.summary).isEqualTo(form.summary);
    });
  }

  @Test
  @Transactional
  public void byTag() {
    ArticleForm form = new ArticleForm();
    form.uri = "tag-test";
    form.title = "tag test title";
    form.labels = Set.of("tag-test-label");

    createArticle(form);

    mvc.get().uri("/api/articles")
            .queryParam("tag", "tag-test-label")
            .queryParam("page", "1")
            .queryParam("size", "10")
            .assertThat().hasStatusOk()
            .hasContentType(MediaType.APPLICATION_JSON)
            .bodyJson()
            .convertTo(new ParameterizedTypeReference<Pagination<ArticleItem>>() { })
            .satisfies(pagination -> {
              assertThat(pagination.getData()).isNotEmpty();
              assertThat(pagination.getData().get(0)).extracting("title").isEqualTo("tag test title");
            });
  }

  @Test
  @Transactional
  public void updatePageView() {
    ArticleForm form = new ArticleForm();
    form.uri = "pv-test";
    form.title = "pv test title";

    createArticle(form);

    // 获取文章详情以拿到 ID，然后 PATCH 更新 PV
    mvc.get().uri("/api/articles/{uri}", form.uri)
            .assertThat()
            .hasStatusOk()
            .bodyJson()
            .convertTo(Article.class)
            .satisfies(article -> {
              client.patch().uri("/api/articles/{id}/pv", article.getId())
                      .header("Referer", "https://example.com")
                      .exchange()
                      .expectStatus().isOk();
            });
  }

  @Test
  public void updatePageViewNotFound() {
    // 更新不存在的文章 PV，请求本身应成功返回
    client.patch().uri("/api/articles/{id}/pv", 999999999L)
            .header("Referer", "https://example.com")
            .exchange()
            .expectStatus().isOk();
  }

  @Test
  @Transactional
  public void findArticleTags() {
    ArticleForm form = new ArticleForm();
    form.uri = "tags-test";
    form.title = "tags test title";
    form.labels = Set.of("java", "infra");

    createArticle(form);

    // 获取文章详情以拿到 ID，然后查询标签
    mvc.get().uri("/api/articles/{uri}", form.uri)
            .assertThat()
            .hasStatusOk()
            .bodyJson()
            .convertTo(Article.class)
            .satisfies(article -> {
              mvc.get().uri("/api/articles/{id}/tags", article.getId())
                      .assertThat().hasStatusOk()
                      .hasContentType(MediaType.APPLICATION_JSON)
                      .bodyJson()
                      .convertTo(new ParameterizedTypeReference<Set<String>>() { })
                      .satisfies(tags -> {
                        assertThat(tags).contains("java", "infra");
                      });
            });
  }

  @Test
  @Transactional
  public void mostPopular() {
    ArticleForm form1 = new ArticleForm();
    form1.uri = "popular-1";
    form1.title = "popular article 1";
    createArticle(form1);

    ArticleForm form2 = new ArticleForm();
    form2.uri = "popular-2";
    form2.title = "popular article 2";
    createArticle(form2);

    mvc.get().uri("/api/articles")
            .queryParam("most-popular", "")
            .queryParam("page", "1")
            .queryParam("size", "10")
            .assertThat().hasStatusOk()
            .hasContentType(MediaType.APPLICATION_JSON)
            .bodyJson()
            .convertTo(new ParameterizedTypeReference<List<ArticleItem>>() { })
            .satisfies(list -> {
              assertThat(list).isNotEmpty();
            });
  }

  private void createArticle(ArticleForm form) {
    client.post().uri("/api/console/articles").contentType(MediaType.APPLICATION_JSON)
            .body(form)
            .exchange()
            .expectStatus()
            .isCreated();
  }

  private void createCategoryArticle(String category, String uri) {
    ArticleForm form = new ArticleForm();
    form.uri = uri;
    form.title = uri;
    form.category = category;
    createArticle(form);
  }

  private Pagination<ArticleItem> getCategoryArticles(String category, int size) {
    return mvc.get().uri("/api/articles")
            .queryParam("category", category)
            .queryParam("page", "1")
            .queryParam("size", Integer.toString(size))
            .assertThat()
            .hasStatusOk()
            .bodyJson()
            .convertTo(new ParameterizedTypeReference<Pagination<ArticleItem>>() { })
            .actual();
  }

}
