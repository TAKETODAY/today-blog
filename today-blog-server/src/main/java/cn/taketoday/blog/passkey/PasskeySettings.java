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
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import cn.taketoday.blog.problem.ProblemException;
import cn.taketoday.blog.setting.Setting;
import cn.taketoday.blog.setting.SettingService;
import infra.stereotype.Component;

/**
 * 保存在站点设置中的 WebAuthn 信任边界。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/08
 */
@Component
public class PasskeySettings {

  private static final String PREFIX = "auth.passkey.";

  static final String ENABLED = PREFIX + "enabled";

  static final String RELYING_PARTY_ID = PREFIX + "relyingPartyId";

  static final String ORIGINS = PREFIX + "origins";

  static final String REVISION = PREFIX + "revision";

  private static final Policy DISABLED = new Policy(false, "", Set.of(), "");

  private final SettingService settings;

  public PasskeySettings(SettingService settings) {
    this.settings = settings;
  }

  public static boolean isManagedSetting(@Nullable String name) {
    return name != null && name.startsWith(PREFIX);
  }

  Policy current() {
    var snapshot = settings.getSettingsMap();
    String enabled = snapshot.get(ENABLED);
    String rpId = snapshot.get(RELYING_PARTY_ID);
    String origins = snapshot.get(ORIGINS);
    String revision = snapshot.get(REVISION);
    if ((!"true".equals(enabled) && !"false".equals(enabled)) || rpId == null || origins == null || revision == null) {
      return DISABLED;
    }
    Policy policy = parse(Boolean.parseBoolean(enabled), rpId, origins, revision);
    return policy != null ? policy : DISABLED;
  }

  Policy save(boolean enabled, String rpId, String origins) {
    Policy policy = parse(enabled, rpId, origins, UUID.randomUUID().toString());
    if (policy == null) {
      throw new ProblemException(PasskeyProblems.INVALID_SETTINGS);
    }
    settings.update(List.of(
            privateSetting(ENABLED, Boolean.toString(policy.enabled())),
            privateSetting(RELYING_PARTY_ID, policy.rpId()),
            privateSetting(ORIGINS, policy.originList()),
            privateSetting(REVISION, policy.revision())));
    return policy;
  }

  private static Setting privateSetting(String name, String value) {
    Setting setting = new Setting(name, value);
    setting.setOpen(false);
    return setting;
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
