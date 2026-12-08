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
 * along with this program.  If not, see [https://www.gnu.org/licenses/]
 */

package cn.taketoday.blog.passkey;

import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import cn.taketoday.blog.model.Option;
import cn.taketoday.blog.problem.ProblemException;
import cn.taketoday.blog.service.OptionService;
import infra.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * 保存在站点 Options 中的 WebAuthn 信任边界。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/08
 */
@Component
public class PasskeySettings {

  public static final String OPTION = "auth.passkey";

  private static final JsonMapper json = JsonMapper.builder().build();

  private static final Policy DISABLED = new Policy(false, "", Set.of(), "");

  private final OptionService options;

  public PasskeySettings(OptionService options) {
    this.options = options;
  }

  Policy current() {
    String value = options.getOptionValue(OPTION);
    if (value != null) {
      try {
        var node = json.readTree(value);
        Policy policy = parse(node.path("enabled").asBoolean(false), node.path("rpId").asString(""),
                node.path("origins").asString(""), node.path("revision").asString(""));
        if (policy != null) {
          return policy;
        }
      }
      catch (JacksonException ignored) {
        // Malformed stored settings must not prevent password login or settings recovery.
      }
    }
    return DISABLED;
  }

  Policy save(boolean enabled, String rpId, String origins) {
    Policy policy = parse(enabled, rpId, origins, UUID.randomUUID().toString());
    if (policy == null) {
      throw new ProblemException(PasskeyProblems.INVALID_SETTINGS);
    }
    var node = json.createObjectNode().put("enabled", policy.enabled()).put("rpId", policy.rpId())
            .put("origins", policy.originList()).put("revision", policy.revision());
    Option option = new Option(OPTION, node.toString());
    option.setOpen(false);
    options.update(option);
    return policy;
  }

  private static @Nullable Policy parse(boolean enabled, String rpId, String origins, String revision) {
    String domain = rpId.trim();
    Set<String> allowedOrigins = origins.isBlank() ? Set.of() : Arrays.stream(origins.split("[,\\r\\n]+", -1))
            .map(String::trim).filter(origin -> !origin.isEmpty()).collect(Collectors.toUnmodifiableSet());
    if ((enabled && (domain.isEmpty() || allowedOrigins.isEmpty())) || (domain.isEmpty() && !allowedOrigins.isEmpty())
            || (!domain.isEmpty() && (domain.length() > 253
            || !domain.matches("localhost|[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+")))
            || allowedOrigins.stream().anyMatch(origin -> !validOrigin(domain, origin))) {
      return null;
    }
    return new Policy(enabled, domain, allowedOrigins, revision);
  }

  private static boolean validOrigin(String rpId, String origin) {
    URI uri;
    try {
      uri = URI.create(origin);
    }
    catch (IllegalArgumentException ignored) {
      return false;
    }
    String host = uri.getHost();
    if (host == null || (!host.equals(rpId) && !host.endsWith("." + rpId))) {
      return false;
    }
    boolean https = "https".equals(uri.getScheme());
    boolean localhost = "http".equals(uri.getScheme()) && "localhost".equals(host);
    int port = uri.getPort();
    if ((!https && !localhost) || port == 0 || port > 65535) {
      return false;
    }
    String canonical = uri.getScheme() + "://" + host;
    if (port != -1 && port != (https ? 443 : 80)) {
      canonical += ":" + port;
    }
    return origin.equals(canonical);
  }

  record Policy(boolean enabled, String rpId, Set<String> origins, String revision) {

    boolean permits(@Nullable String origin) {
      return enabled && origin != null && origins.contains(origin);
    }

    String originList() {
      return origins.stream().sorted().collect(Collectors.joining("\n"));
    }
  }
}
