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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import cn.taketoday.blog.config.LoginSessions;
import cn.taketoday.blog.file.RuntimeDirectory;
import cn.taketoday.blog.model.ApiKey;
import cn.taketoday.blog.model.Article;
import cn.taketoday.blog.model.Attachment;
import cn.taketoday.blog.model.Blogger;
import cn.taketoday.blog.model.Comment;
import cn.taketoday.blog.model.enums.ApiKeyScope;
import cn.taketoday.blog.model.enums.CommentStatus;
import cn.taketoday.blog.model.enums.PostStatus;
import cn.taketoday.blog.service.ApiKeyService;
import cn.taketoday.blog.service.BloggerService;
import cn.taketoday.blog.util.FileUtils;
import cn.taketoday.blog.web.WebAPITest;
import infra.beans.factory.annotation.Autowired;
import infra.core.ParameterizedTypeReference;
import infra.http.MediaType;
import infra.persistence.EntityManager;
import infra.session.SessionRepository;
import infra.test.web.mock.assertj.MockMvcTester;
import infra.transaction.annotation.Transactional;
import infra.web.mock.MockMemoryFilePart;

import static infra.session.HeaderSessionIdResolver.HEADER_AUTHENTICATION_INFO;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * API Key 管理接口的 HTTP 与数据库集成测试。
 */
@WebAPITest
@Transactional
class ApiKeyConsoleHttpHandlerIntegrationTests {

  private static final String ARTICLES = "/api/console/articles";

  private static final String ATTACHMENTS = "/api/console/attachments";

  private static final String COMMENTS = "/api/console/comments";

  private static final String SCOPES = "/api/console/api-keys/scopes";

  private static final String ARTICLE = """
          {"title":"Scoped article","uri":"scoped-article","status":"DRAFT","content":"draft body"}
          """;

  @Autowired
  private MockMvcTester mvc;

  @Autowired
  private EntityManager entityManager;

  @Autowired
  private SessionRepository sessions;

  @Autowired
  private ApiKeyService service;

  @Autowired
  private BloggerService bloggers;

  private Blogger owner;

  @Test
  void readOnlyKeyCannotWriteOrInheritBrowserPrivileges() {
    String value = service.create("read only", Set.of(ApiKeyScope.ARTICLE_READ)).value();
    mvc.get().uri(ARTICLES).header("X-API-Key", value).assertThat().hasStatusOk();
    mvc.post().uri(ARTICLES).header("X-API-Key", value).contentType(MediaType.APPLICATION_JSON)
            .content(ARTICLE).assertThat().hasStatus(403);
    mvc.put().uri(ARTICLES + "/1?pinned=true").header("X-API-Key", value).assertThat().hasStatus(403);
    mvc.delete().uri(ARTICLES + "/1").header("X-API-Key", value).assertThat().hasStatus(403);
    mvc.get().uri("/api/console/api-keys").header("X-API-Key", value).assertThat().hasStatus(403);
    mvc.post().uri("/api/console/api-keys").header("X-API-Key", value).contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"extra key\",\"scopes\":[\"article:write\"]}").assertThat().hasStatus(403);
    mvc.get().uri("/api/auth").header("X-API-Key", value).assertThat().hasStatus(403);
    mvc.get().uri("/api/auth/passkeys").header("X-API-Key", value).assertThat().hasStatus(404);
    mvc.get().uri("/api/console/sessions").header("X-API-Key", value).assertThat().hasStatus(403);
  }

  @Test
  void writeOnlyKeyCanCreateButCannotReadPrivateArticles() {
    String value = service.create("write only", Set.of(ApiKeyScope.ARTICLE_WRITE)).value();
    mvc.post().uri(ARTICLES).header("Authorization", "Bearer " + value).contentType(MediaType.APPLICATION_JSON)
            .content(ARTICLE).assertThat().hasStatus(201);
    mvc.get().uri(ARTICLES).header("X-API-Key", value).assertThat().hasStatus(403);
    mvc.get().uri("/api/articles/scoped-article").header("X-API-Key", value).assertThat().hasStatus(403);
  }

  @Test
  void scopeCatalogRequiresBloggerSession() {
    mvc.get().uri(SCOPES).assertThat().hasStatusOk()
            .bodyJson().convertTo(new ParameterizedTypeReference<List<String>>() { })
            .satisfies(scopes -> assertThat(scopes).containsExactlyInAnyOrder("article:read", "article:write",
                    "attachment:upload", "article:draft", "attachment:read", "statistics:read", "comment:read", "comment:moderate"));

    String value = service.create("upload only", Set.of(ApiKeyScope.ATTACHMENT_UPLOAD)).value();
    mvc.get().uri(SCOPES).header("X-API-Key", value).assertThat().hasStatus(403);
    mvc.get().uri(SCOPES).header(HEADER_AUTHENTICATION_INFO, "anonymous-key-manager").assertThat().hasStatus(401);
  }

  @Test
  void draftKeyCanCreateAndEditOnlyDrafts() {
    String value = service.create("draft editor", Set.of(ApiKeyScope.ARTICLE_DRAFT)).value();
    String drafts = ARTICLES + "/drafts";
    String form = """
            {"title":"Scoped draft","uri":"scoped-draft","content":"draft body"}
            """;
    var created = mvc.post().uri(drafts).header("X-API-Key", value).contentType(MediaType.APPLICATION_JSON)
            .content(form).assertThat().hasStatus(201).bodyJson();
    Article draft = entityManager.findFirst(Article.class, Map.of("uri", "scoped-draft"));
    assertThat(draft).isNotNull();
    assertThat(draft.getStatus()).isEqualTo(PostStatus.DRAFT);
    long id = draft.getId();
    created.convertTo(ArticleConsoleHttpHandler.DraftCreated.class).isEqualTo(new ArticleConsoleHttpHandler.DraftCreated(id));

    mvc.put().uri(drafts + "/{id}", id).header("X-API-Key", value).contentType(MediaType.APPLICATION_JSON)
            .content(form.replace("Scoped draft", "Edited draft")).assertThat().hasStatus(204);
    assertThat(entityManager.findById(Article.class, id).getTitle()).isEqualTo("Edited draft");

    for (String status : List.of("PUBLISHED", "RECYCLE")) {
      String nonDraft = ARTICLE.replace("DRAFT", status);
      mvc.post().uri(drafts).header("X-API-Key", value).contentType(MediaType.APPLICATION_JSON)
              .content(nonDraft).assertThat().hasStatus(403);
      mvc.put().uri(drafts + "/{id}", id).header("X-API-Key", value).contentType(MediaType.APPLICATION_JSON)
              .content(nonDraft).assertThat().hasStatus(403);
    }
    mvc.get().uri(ARTICLES).header("X-API-Key", value).assertThat().hasStatus(403);
    mvc.put().uri(ARTICLES + "/{id}?status=PUBLISHED", id).header("X-API-Key", value).assertThat().hasStatus(403);
    mvc.put().uri(ARTICLES + "/{id}?pinned=true", id).header("X-API-Key", value).assertThat().hasStatus(403);
    mvc.delete().uri(ARTICLES + "/{id}", id).header("X-API-Key", value).assertThat().hasStatus(403);

    Article published = entityManager.findById(Article.class, id);
    published.setStatus(PostStatus.PUBLISHED);
    entityManager.updateById(published);
    mvc.put().uri(drafts + "/{id}", id).header("X-API-Key", value).contentType(MediaType.APPLICATION_JSON)
            .content(form).assertThat().hasStatus(403);
    Article unchanged = entityManager.findById(Article.class, id);
    assertThat(unchanged.getStatus()).isEqualTo(PostStatus.PUBLISHED);
    assertThat(unchanged.getTitle()).isEqualTo("Edited draft");
  }

  @Test
  void attachmentReadKeyCanOnlyQueryAttachments() {
    String value = service.create("attachment reader", Set.of(ApiKeyScope.ATTACHMENT_READ)).value();
    var attachment = new Attachment();
    attachment.setName("scope-photo.png");
    attachment.setUri("/upload/scope-photo.png");
    attachment.setLocation(attachment.getUri());
    entityManager.persist(attachment);
    mvc.get().uri(ATTACHMENTS).header("X-API-Key", value).assertThat().hasStatusOk();
    mvc.get().uri(ATTACHMENTS + "/{id}", attachment.getId()).header("X-API-Key", value)
            .assertThat().hasStatusOk().bodyJson().extractingPath("$.name").isEqualTo("scope-photo.png");
    var file = new MockMemoryFilePart("file", "scope-photo.png", "image/png", new byte[] { 1 });
    mvc.post().uri(ATTACHMENTS).multipart().file(file).header("X-API-Key", value).assertThat().hasStatus(403);
    mvc.delete().uri(ATTACHMENTS + "/{id}", attachment.getId()).header("X-API-Key", value).assertThat().hasStatus(403);
  }

  @Test
  void statisticsReadKeyCanOnlyReadDailyAggregates() {
    String value = service.create("statistics reader", Set.of(ApiKeyScope.STATISTICS_READ)).value();
    for (String prefix : List.of("/api/console/statistics", "/api/statistics")) {
      mvc.get().uri(prefix + "/pv").header("X-API-Key", value).assertThat().hasStatusOk();
      for (String path : List.of("/dashboard", "/os", "/visit-geography")) {
        mvc.get().uri(prefix + path).header("X-API-Key", value).assertThat().hasStatus(403);
      }
    }
    mvc.get().uri("/api/console/pv").header("X-API-Key", value).assertThat().hasStatus(403);
  }

  @Test
  void commentReadAndModerationAreIndependentAndDoNotExposeEmail() {
    String reader = service.create("comment reader", Set.of(ApiKeyScope.COMMENT_READ)).value();
    String moderator = service.create("comment moderator", Set.of(ApiKeyScope.COMMENT_MODERATE)).value();
    var comment = new Comment();
    comment.setArticleId(1L);
    comment.setContent("Needs review");
    comment.setCommenter("Reader");
    comment.setCommenterSite("https://private.example.test");
    comment.setEmail("private@example.test");
    comment.setStatus(CommentStatus.CHECKING);
    entityManager.persist(comment);
    long id = comment.getId();

    mvc.get().uri(COMMENTS + "?status=CHECKING").header("X-API-Key", reader).assertThat().hasStatusOk()
            .bodyJson().extractingPath("$.data[0]").asMap()
            .containsEntry("content", "Needs review").doesNotContainKeys("email", "commenterSite");
    mvc.get().uri(COMMENTS + "?email=private@example.test").header("X-API-Key", reader).assertThat().hasStatus(403);
    mvc.get().uri(COMMENTS + "?commenterSite=private.example.test").header("X-API-Key", reader).assertThat().hasStatus(403);
    mvc.get().uri(COMMENTS + "?email=private@example.test").assertThat().hasStatusOk()
            .bodyJson().extractingPath("$.data[0].email").isEqualTo("private@example.test");

    mvc.get().uri(COMMENTS).header("X-API-Key", moderator).assertThat().hasStatus(403);
    mvc.put().uri(COMMENTS + "/{id}?status=RECYCLE", id).header("X-API-Key", reader).assertThat().hasStatus(403);
    mvc.put().uri(COMMENTS + "/{id}", id).header("X-API-Key", moderator).contentType(MediaType.APPLICATION_JSON)
            .content("{\"content\":\"changed\"}").assertThat().hasStatus(403);
    mvc.delete().uri(COMMENTS + "/{id}", id).header("X-API-Key", moderator).assertThat().hasStatus(403);
    mvc.put().uri(COMMENTS + "/{id}?status=RECYCLE", id).header("X-API-Key", moderator).assertThat().hasStatusOk();
    assertThat(entityManager.findById(Comment.class, id).getStatus()).isEqualTo(CommentStatus.RECYCLE);
    assertThat(entityManager.findById(Comment.class, id).getContent()).isEqualTo("Needs review");
  }

  @Test
  void uploadKeyCanCreateAttachmentsButCannotManageThem() throws Exception {
    String value = service.create("upload only", Set.of(ApiKeyScope.ATTACHMENT_UPLOAD)).value();
    String articleKey = service.create("article writer", Set.of(ApiKeyScope.ARTICLE_WRITE)).value();
    var file = new MockMemoryFilePart("file", "scoped-photo.png", "image/png", new byte[] { 1, 2, 3 });
    mvc.post().uri(ATTACHMENTS).multipart().file(file).header("X-API-Key", articleKey)
            .assertThat().hasStatus(403);

    List<Path> uploads = new ArrayList<>();
    try {
      for (int i = 0; i < 2; i++) {
        mvc.post().uri(ATTACHMENTS).multipart().file(file).header("X-API-Key", value)
                .assertThat().hasStatus(201)
                .bodyJson().convertTo(AttachmentHttpHandler.UploadReturnValue.class)
                .satisfies(upload -> {
                  Path path = RuntimeDirectory.attachments.getPath(FileUtils.relativeUploadPath(upload.uri()));
                  uploads.add(path);
                  assertThat(path).isRegularFile();
                  assertThat(upload.uri()).endsWith(".png").doesNotEndWith("scoped-photo.png");
                });
      }
      assertThat(uploads).hasSize(2).doesNotHaveDuplicates();

      mvc.get().uri(ATTACHMENTS).header("X-API-Key", value).assertThat().hasStatus(403);
      mvc.put().uri(ATTACHMENTS + "/1/sync-aliyun").header("X-API-Key", value).assertThat().hasStatus(403);
      mvc.delete().uri(ATTACHMENTS + "/1").header("X-API-Key", value).assertThat().hasStatus(403);
      mvc.post().uri(ARTICLES).header("X-API-Key", value).contentType(MediaType.APPLICATION_JSON)
              .content(ARTICLE).assertThat().hasStatus(403);
    }
    finally {
      for (Path path : uploads) {
        Files.deleteIfExists(path);
      }
    }
  }

  @Test
  void legacyKeyWithoutScopesCannotReadOrWrite() {
    var created = service.create("legacy", Set.of(ApiKeyScope.ARTICLE_READ));
    created.apiKey().setScopeValues("");
    entityManager.updateById(created.apiKey());

    mvc.get().uri(ARTICLES).header("X-API-Key", created.value()).assertThat().hasStatus(403);
    mvc.post().uri(ARTICLES).header("X-API-Key", created.value()).contentType(MediaType.APPLICATION_JSON)
            .content(ARTICLE).assertThat().hasStatus(403);
  }

  @Test
  void bearerAuthenticatesWithoutChangingExistingSessionAndRevocationTakesEffect() {
    String value = service.create("request identity", Set.of(ApiKeyScope.ARTICLE_READ)).value();
    var session = sessions.retrieveSession("key-only");

    mvc.get().uri(ARTICLES).header("Authorization", "Bearer " + value)
            .header(HEADER_AUTHENTICATION_INFO, session.getId())
            .assertThat().hasStatusOk();
    assertThat(LoginSessions.isBloggerAuthenticated(session)).isFalse();

    ApiKey key = service.list().get(0);
    service.remove(key.getId(), false);
    mvc.get().uri(ARTICLES).header("Authorization", "Bearer " + value)
            .assertThat().hasStatus(401);
  }

  @Test
  void explicitInvalidKeyCannotFallBackToLoggedInBlogger() {
    mvc.get().uri("/api/console/api-keys").header("X-API-Key", "tbk_invalid")
            .assertThat().hasStatus(401);
    mvc.get().uri("/api/console/api-keys").header("X-API-Key", "")
            .assertThat().hasStatus(401);
    mvc.get().uri("/api/console/api-keys").header("Authorization", "Bearer tbk_invalid")
            .assertThat().hasStatus(401);
    mvc.get().uri("/api/console/api-keys").header("Authorization", "Bearer")
            .assertThat().hasStatus(401);
  }

  @Test
  void deletedBloggerKeyCannotAuthenticate() {
    String value = service.create("deleted blogger key", Set.of(ApiKeyScope.ARTICLE_READ)).value();
    entityManager.delete(Blogger.class, owner.getId());
    mvc.get().uri("/api/auth").header("X-API-Key", value).assertThat().hasStatus(401);
  }

  @BeforeEach
  void readSiteBlogger() {
    owner = bloggers.getBlogger();
  }

  @AfterEach
  void clearCachedBlogger() {
    bloggers.setBlogger(null);
  }

  @Test
  void createListAndRevoke() {
    mvc.post().uri("/api/console/api-keys")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"automation\",\"scopes\":[\"article:read\",\"article:write\",\"attachment:upload\"]}")
            .assertThat().hasStatus(201)
            .bodyJson().convertTo(ApiKeyConsoleHttpHandler.CreatedApiKey.class)
            .satisfies(created -> {
              assertThat(created.value()).startsWith("tbk_");
              assertThat(created.apiKey().id()).isPositive();
              assertThat(created.apiKey().scopes()).containsExactly("article:read", "article:write", "attachment:upload");

              ApiKey stored = entityManager.findById(ApiKey.class, created.apiKey().id());
              assertThat(stored).isNotNull();
              assertThat(stored.getKeyHash()).hasSize(64).isNotEqualTo(created.value());
              mvc.post().uri(ARTICLES).header("X-API-Key", created.value()).contentType(MediaType.APPLICATION_JSON)
                      .content(ARTICLE).assertThat().hasStatus(201);
              mvc.get().uri(ARTICLES).header("X-API-Key", created.value()).assertThat().hasStatusOk();

              mvc.get().uri("/api/console/api-keys")
                      .assertThat().hasStatusOk()
                      .bodyJson().convertTo(new ParameterizedTypeReference<List<ApiKeyConsoleHttpHandler.ApiKeyView>>() { })
                      .satisfies(keys -> {
                        assertThat(keys).hasSize(1);
                        assertThat(keys.get(0).name()).isEqualTo("automation");
                        assertThat(keys.get(0).scopes()).containsExactly("article:read", "article:write", "attachment:upload");
                        assertThat(keys.get(0).lastUsedAt()).isNotNull();
                      });

              mvc.post().uri("/api/console/api-keys/{id}/revoke", stored.getId())
                      .assertThat().hasStatus(204);
              assertThat(service.findActive(created.value())).isNull();
              assertThat(entityManager.findById(ApiKey.class, stored.getId()).getRevokedAt()).isNotNull();
            });
  }

  @Test
  void deleteRemovesKey() {
    ApiKeyService.CreatedApiKey created = service.create("to delete", Set.of(ApiKeyScope.ARTICLE_READ));

    mvc.delete().uri("/api/console/api-keys/{id}", created.apiKey().getId())
            .assertThat().hasStatus(204);
    assertThat(entityManager.findById(ApiKey.class, created.apiKey().getId())).isNull();
  }

  @Test
  void blankNameIsRejected() {
    mvc.post().uri("/api/console/api-keys")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\" \",\"scopes\":[\"article:read\"]}")
            .assertThat().hasStatus(400);
    assertThat(service.list()).isEmpty();
  }

  @Test
  void rejectsMissingEmptyAndUnknownScopes() {
    for (String body : List.of("{\"name\":\"none\"}", "{\"name\":\"empty\",\"scopes\":[]}",
            "{\"name\":\"unknown\",\"scopes\":[\"article:read\",\"admin:write\"]}")) {
      mvc.post().uri("/api/console/api-keys").contentType(MediaType.APPLICATION_JSON)
              .content(body).assertThat().hasStatus(400);
    }
    assertThat(service.list()).isEmpty();
  }

  @Test
  void anonymousSessionCannotManageSiteKeys() {
    ApiKeyService.CreatedApiKey created = service.create("site key", Set.of(ApiKeyScope.ARTICLE_READ));
    mvc.get().uri("/api/console/api-keys")
            .header(HEADER_AUTHENTICATION_INFO, "anonymous-key-manager")
            .assertThat().hasStatus(401);
    mvc.post().uri("/api/console/api-keys/{id}/revoke", created.apiKey().getId())
            .header(HEADER_AUTHENTICATION_INFO, "anonymous-key-manager")
            .assertThat().hasStatus(401);
    assertThat(entityManager.findById(ApiKey.class, created.apiKey().getId()).revoked()).isFalse();
    mvc.delete().uri("/api/console/api-keys/{id}", created.apiKey().getId())
            .header(HEADER_AUTHENTICATION_INFO, "anonymous-key-manager")
            .assertThat().hasStatus(401);
    assertThat(entityManager.findById(ApiKey.class, created.apiKey().getId())).isNotNull();
  }
}
