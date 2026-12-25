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

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import cn.taketoday.blog.model.ApiKey;
import cn.taketoday.blog.model.enums.ApiKeyScope;
import cn.taketoday.blog.problem.CommonProblems;
import cn.taketoday.blog.problem.ProblemException;
import cn.taketoday.blog.service.ApiKeyService;
import cn.taketoday.blog.web.interceptor.RequiresBlogger;
import infra.http.HttpStatus;
import infra.web.annotation.DELETE;
import infra.web.annotation.GET;
import infra.web.annotation.POST;
import infra.web.annotation.PathVariable;
import infra.web.annotation.RequestBody;
import infra.web.annotation.RequestMapping;
import infra.web.annotation.ResponseStatus;
import infra.web.annotation.RestController;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;

/**
 * 博主 API Key 管理接口。
 */
@RequiresBlogger
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/console/api-keys")
class ApiKeyConsoleHttpHandler {

  private final ApiKeyService apiKeyService;

  @GET
  public List<ApiKeyView> list() {
    return apiKeyService.list().stream().map(ApiKeyView::from).toList();
  }

  @GET("/scopes")
  public List<String> scopes() {
    return Arrays.stream(ApiKeyScope.values()).map(ApiKeyScope::value).toList();
  }

  @POST
  @ResponseStatus(HttpStatus.CREATED)
  public CreatedApiKey create(@Valid @RequestBody CreateApiKeyRequest request) {
    Set<ApiKeyScope> scopes;
    try {
      scopes = ApiKeyScope.parse(request.scopes);
    }
    catch (IllegalArgumentException ex) {
      throw new ProblemException(CommonProblems.INVALID_REQUEST);
    }
    ApiKeyService.CreatedApiKey created = apiKeyService.create(request.name, scopes);
    return new CreatedApiKey(ApiKeyView.from(created.apiKey()), created.value());
  }

  @DELETE("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(@PathVariable long id) {
    apiKeyService.remove(id, true);
  }

  @POST("/{id}/revoke")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void revoke(@PathVariable long id) {
    apiKeyService.remove(id, false);
  }

  static class CreateApiKeyRequest {
    @NotBlank
    @Size(max = 100)
    public String name;

    @NotEmpty
    public List<String> scopes;
  }

  record CreatedApiKey(ApiKeyView apiKey, String value) {
  }

  record ApiKeyView(long id, String name, List<String> scopes, Instant createdAt,
          @Nullable Instant lastUsedAt, @Nullable Instant revokedAt) {

    static ApiKeyView from(ApiKey key) {
      var scopes = key.scopes().stream().sorted().map(ApiKeyScope::value).toList();
      return new ApiKeyView(key.getId(), key.getName(), scopes, key.getCreatedAt(), key.getLastUsedAt(), key.getRevokedAt());
    }
  }
}
