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

package cn.taketoday.blog.setting;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 保护设置值的版本化文本格式，由 API 和运维 CLI 共用。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/17
 */
public final class SecretSettingsCipher {

  public static final Path DEFAULT_KEY_FILE = Path.of("/etc/today-blog/settings.keys");

  public static final String KEY_FILE_ENV = "TODAY_BLOG_SETTINGS_KEY_FILE";

  public static final int MAX_VALUE_BYTES = 8192;

  private static final String PREFIX = "enc:";

  private static final String VERSION = "v1";

  private static final int NONCE_SIZE = 12;

  private static final int TAG_BITS = 128;

  private static final SecureRandom RANDOM = new SecureRandom();

  private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();

  private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

  private final String active;

  private final Map<String, SecretKeySpec> keys;

  private SecretSettingsCipher(String active, Map<String, SecretKeySpec> keys) {
    this.active = active;
    this.keys = Map.copyOf(keys);
  }

  public static Path configuredKeyFile() {
    String configured = System.getenv(KEY_FILE_ENV);
    if (configured != null && !configured.isBlank()) {
      return Path.of(configured);
    }
    String credentials = System.getenv("CREDENTIALS_DIRECTORY");
    return credentials == null || credentials.isBlank() ? DEFAULT_KEY_FILE : Path.of(credentials, "settings.keys");
  }

  public static SecretSettingsCipher load(Path file) {
    try {
      if (!file.isAbsolute() || !file.equals(file.normalize()) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
        throw unavailable();
      }
      if (Files.getFileStore(file).supportsFileAttributeView("posix")) {
        var permissions = Files.getPosixFilePermissions(file, LinkOption.NOFOLLOW_LINKS);
        if (permissions.stream().anyMatch(permission -> switch (permission) {
          case OWNER_READ, OWNER_WRITE, GROUP_READ -> false;
          default -> true;
        })) {
          throw unavailable();
        }
        for (Path parent = file.getParent(); parent != null; parent = parent.getParent()) {
          var parentPermissions = Files.getPosixFilePermissions(parent, LinkOption.NOFOLLOW_LINKS);
          if (Files.isSymbolicLink(parent) || parentPermissions.contains(PosixFilePermission.GROUP_WRITE)
                  || parentPermissions.contains(PosixFilePermission.OTHERS_WRITE)) {
            throw unavailable();
          }
        }
      }
      String active = null;
      var keys = new HashMap<String, SecretKeySpec>();
      try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS);
              var reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.US_ASCII.newDecoder()))) {
        for (String line; (line = reader.readLine()) != null;) {
          line = line.strip();
          if (line.isEmpty() || line.startsWith("#")) {
            continue;
          }
          int equals = line.indexOf('=');
          if (equals < 0) {
            throw unavailable();
          }
          String name = line.substring(0, equals);
          String value = line.substring(equals + 1);
          if (name.equals("active") && active == null && validId(value)) {
            active = value;
          }
          else if (name.startsWith("key.") && validId(name.substring(4)) && value.length() == 43) {
            byte[] key = DECODER.decode(value);
            try {
              if (key.length != 32 || !ENCODER.encodeToString(key).equals(value)
                      || keys.putIfAbsent(name.substring(4), new SecretKeySpec(key, "AES")) != null) {
                throw unavailable();
              }
            }
            finally {
              Arrays.fill(key, (byte) 0);
            }
          }
          else {
            throw unavailable();
          }
        }
      }
      if (active == null || !keys.containsKey(active)) {
        throw unavailable();
      }
      return new SecretSettingsCipher(active, keys);
    }
    catch (IOException | IllegalArgumentException | SecurityException ex) {
      throw unavailable();
    }
  }

  public static boolean hasEnvelope(String value) {
    return value.startsWith(PREFIX);
  }

  public String encrypt(String name, String value) {
    byte[] plain = value.getBytes(StandardCharsets.UTF_8);
    try {
      if (plain.length == 0 || plain.length > MAX_VALUE_BYTES) {
        throw unavailable();
      }
      byte[] nonce = new byte[NONCE_SIZE];
      RANDOM.nextBytes(nonce);
      byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, name, active, nonce).doFinal(plain);
      return PREFIX + VERSION + ':' + active + ':'
              + ENCODER.encodeToString(ByteBuffer.allocate(nonce.length + encrypted.length).put(nonce).put(encrypted).array());
    }
    catch (GeneralSecurityException ex) {
      throw unavailable();
    }
    finally {
      Arrays.fill(plain, (byte) 0);
    }
  }

  public String decrypt(String name, String value) {
    try {
      if (value.length() > 2 * MAX_VALUE_BYTES) {
        throw unavailable();
      }
      String[] parts = value.split(":", 4);
      if (parts.length != 4 || !parts[0].equals("enc") || !parts[1].equals(VERSION) || !validId(parts[2])) {
        throw unavailable();
      }
      byte[] payload = DECODER.decode(parts[3]);
      if (payload.length <= NONCE_SIZE + TAG_BITS / 8 || payload.length > NONCE_SIZE + TAG_BITS / 8 + MAX_VALUE_BYTES
              || !ENCODER.encodeToString(payload).equals(parts[3])) {
        throw unavailable();
      }
      byte[] nonce = Arrays.copyOf(payload, NONCE_SIZE);
      byte[] plain = cipher(Cipher.DECRYPT_MODE, name, parts[2], nonce).doFinal(payload, NONCE_SIZE, payload.length - NONCE_SIZE);
      try {
        return new String(plain, StandardCharsets.UTF_8);
      }
      finally {
        Arrays.fill(plain, (byte) 0);
      }
    }
    catch (GeneralSecurityException | IllegalArgumentException ex) {
      throw unavailable();
    }
  }

  public String rotate(String name, String value) {
    String plain = decrypt(name, value);
    return value.startsWith(PREFIX + VERSION + ':' + active + ':') ? value : encrypt(name, plain);
  }

  private Cipher cipher(int mode, String name, String keyId, byte[] nonce) throws GeneralSecurityException {
    SecretKeySpec key = keys.get(keyId);
    if (key == null) {
      throw unavailable();
    }
    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, nonce));
    cipher.updateAAD((VERSION + ':' + keyId + ':' + name).getBytes(StandardCharsets.UTF_8));
    return cipher;
  }

  private static boolean validId(String value) {
    return value.matches("[a-zA-Z0-9_-]{1,32}");
  }

  private static IllegalStateException unavailable() {
    return new IllegalStateException("敏感设置或密钥不可用");
  }

}
