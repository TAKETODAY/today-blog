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

import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Set;

import cn.taketoday.blog.model.ApiKey;
import cn.taketoday.blog.model.enums.ApiKeyScope;
import cn.taketoday.blog.service.ApiKeyService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * API Key 管理接口测试。
 */
class ApiKeyConsoleHttpHandlerTests {

  private final ApiKeyService service = mock(ApiKeyService.class);

  private final ApiKeyConsoleHttpHandler handler = new ApiKeyConsoleHttpHandler(service);

  @Test
  void createReturnsSecretFromService() {
    ApiKey key = new ApiKey();
    key.setId(7L);
    key.setScopeValues("article:read");
    ApiKeyConsoleHttpHandler.CreateApiKeyRequest request = new ApiKeyConsoleHttpHandler.CreateApiKeyRequest();
    request.name = "automation";
    request.scopes = List.of("article:read");
    var scopes = Set.of(ApiKeyScope.ARTICLE_READ);
    when(service.create("automation", scopes)).thenReturn(new ApiKeyService.CreatedApiKey(key, "tbk_secret"));

    ApiKeyConsoleHttpHandler.CreatedApiKey response = handler.create(request);

    assertThat(response.apiKey().scopes()).containsExactly("article:read");
    assertThat(response.value()).isEqualTo("tbk_secret");
    verify(service).create("automation", scopes);
  }

  @Test
  void listsSiteKeys() {
    ApiKey key = new ApiKey();
    key.setId(7L);
    key.setName("automation");
    when(service.list()).thenReturn(List.of(key));
    assertThat(handler.list()).singleElement().satisfies(view -> {
      assertThat(view.name()).isEqualTo("automation");
      assertThat(view.scopes()).isEmpty();
    });
  }

  @Test
  void deletesKey() {
    handler.delete(7L);
    verify(service).remove(7L, true);
  }

  @Test
  void revokesKey() {
    handler.revoke(7L);
    verify(service).remove(7L, false);
  }

  @Test
  void responsesDoNotExposeStoredDigest() throws Exception {
    ApiKey key = new ApiKey();
    key.setId(7L);
    key.setName("automation");
    key.setKeyHash("private-digest");
    JsonMapper mapper = JsonMapper.builder().build();

    var view = ApiKeyConsoleHttpHandler.ApiKeyView.from(key);
    assertThat(mapper.writeValueAsString(List.of(view)))
            .contains("automation").doesNotContain("keyHash", "private-digest", "tbk_secret");
    assertThat(mapper.writeValueAsString(new ApiKeyConsoleHttpHandler.CreatedApiKey(view, "tbk_secret")))
            .contains("tbk_secret").doesNotContain("keyHash", "private-digest");
  }
}
