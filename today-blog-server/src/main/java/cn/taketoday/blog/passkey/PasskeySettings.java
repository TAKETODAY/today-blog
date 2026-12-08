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
import java.util.stream.Collectors;

import infra.beans.factory.annotation.Value;
import infra.stereotype.Component;

/**
 * 部署时显式指定的 WebAuthn 信任边界。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/08
 */
@Component
public class PasskeySettings {

  final boolean enabled;

  final String rpId;

  final Set<String> origins;

  public PasskeySettings(@Value("${blog.auth.passkey.enabled:false}") boolean enabled,
          @Value("${blog.auth.passkey.rp-id:}") String rpId,
          @Value("${blog.auth.passkey.origins:}") String origins) {
    this.enabled = enabled;
    this.rpId = rpId.trim();
    this.origins = enabled ? Arrays.stream(origins.split(",", -1)).map(String::trim)
            .collect(Collectors.toUnmodifiableSet()) : Set.of();
    if (enabled && (!this.rpId.matches("localhost|[a-z0-9-]+(\\.[a-z0-9-]+)+")
            || this.origins.stream().anyMatch(origin -> !validOrigin(origin)))) {
      throw new IllegalArgumentException("Invalid blog.auth.passkey RP ID or origins");
    }
  }

  public boolean permits(@Nullable String origin) {
    return enabled && origin != null && origins.contains(origin);
  }

  private boolean validOrigin(String origin) {
    URI uri = URI.create(origin);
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
}
