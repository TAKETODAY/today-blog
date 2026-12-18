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

import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import cn.taketoday.blog.BlogConstant;
import cn.taketoday.blog.problem.CommonProblems;
import cn.taketoday.blog.problem.ProblemException;
import cn.taketoday.blog.util.StringUtils;
import cn.taketoday.blog.web.Pageable;
import cn.taketoday.blog.web.Pagination;
import infra.beans.BeanMetadata;
import infra.beans.BeanProperty;
import infra.beans.factory.BeanFactory;
import infra.context.ApplicationEventPublisher;
import infra.context.annotation.ImportRuntimeHints;
import infra.core.env.ConfigurableEnvironment;
import infra.core.env.EnumerablePropertySource;
import infra.lang.Unmodifiable;
import infra.persistence.EntityManager;
import infra.sql.init.dependency.DependsOnDatabaseInitialization;
import infra.stereotype.Service;
import infra.transaction.PlatformTransactionManager;
import infra.transaction.TransactionDefinition;
import infra.transaction.support.TransactionTemplate;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 2019-03-16 21:13
 */
@Service
@DependsOnDatabaseInitialization
@ImportRuntimeHints(SettingDefinitions.Hints.class)
public class SettingService {

  public static final String SITE_LOCALE = "site.locale";

  public static final String SITE_TIME_ZONE = "site.timezone";

  private final BeanFactory beanFactory;

  private final SettingDefinitions definitions = new SettingDefinitions();

  private final EntityManager entityManager;

  private final TransactionTemplate transaction;

  private final ConfigurableEnvironment environment;

  private final @Nullable String keyFile;

  private final List<SettingPolicy> policies;

  private final ApplicationEventPublisher eventPublisher;

  private final SettingsPropertySource settingsPropertySource = new SettingsPropertySource("settingsMap", this);

  private final List<SettingGroup> settingGroups;

  private volatile Snapshot snapshot;

  public SettingService(BeanFactory beanFactory, ConfigurableEnvironment environment, ApplicationEventPublisher eventPublisher,
          EntityManager entityManager, PlatformTransactionManager transactionManager, List<SettingPolicy> policies) {
    this.beanFactory = beanFactory;
    this.environment = environment;
    // 在数据库 PropertySource 注册前读取部署配置。
    this.keyFile = environment.getProperty("settings.secret.key-file");
    this.policies = List.copyOf(policies);
    this.eventPublisher = eventPublisher;
    this.entityManager = entityManager;
    this.transaction = new TransactionTemplate(transactionManager);
    // 配置独立提交，避免外层业务回滚后内存仍保留未提交的设置。
    transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    for (SettingDefinition definition : definitions.entries()) {
      validateValue(definition.name(), definition.defaultValue());
    }
    this.snapshot = snapshot(readOverrides());
    this.settingGroups = createSettingGroups(snapshot.values().keySet());
    environment.getPropertySources().addLast(settingsPropertySource);
    onUpdate();
  }

  @Unmodifiable
  public Map<String, String> getSettingsMap() {
    return settingsPropertySource.settingsMap;
  }

  public @Nullable String getSettingValue(String name) {
    return settingsPropertySource.settingsMap.get(name);
  }

  ReadSnapshot readSnapshot(String secretName) {
    SettingDefinition definition = requireSecret(secretName);
    var overrides = readOverrides();
    return new ReadSnapshot(mergeValues(overrides), definition.name(), storedValue(overrides, definition.name()));
  }

  final class ReadSnapshot {

    private final Map<String, String> values;

    private final String secretName;

    private final @Nullable String stored;

    private ReadSnapshot(Map<String, String> values, String secretName, @Nullable String stored) {
      this.values = values;
      this.secretName = secretName;
      this.stored = stored;
    }

    @Nullable String value(String name) {
      return values.get(name);
    }

    String secret() {
      if (stored == null) {
        throw new IllegalStateException("敏感设置尚未设置");
      }
      if (!SecretSettingsCipher.hasEnvelope(stored)) {
        throw new IllegalStateException("敏感设置需要迁移");
      }
      return cipher().decrypt(secretName, stored);
    }
  }

  @Unmodifiable
  public Map<String, String> publicSettings() {
    return settingsPropertySource.publicSettingsMap;
  }

  /**
   * @since 3.3
   */
  public List<SettingView> settings() {
    return listSettings(null, null);
  }

  public synchronized void update(String name, String value) {
    if (name == null || value == null) {
      throw new ProblemException(CommonProblems.INVALID_REQUEST);
    }
    update(Map.of(name, value));
  }

  /**
   * 校验并原子保存一批配置值。未声明的键只有在数据库已存在时才允许修改。
   */
  public synchronized void update(Map<String, String> settings) {
    if (settings.isEmpty()) {
      return;
    }
    snapshot = transaction.execute(status -> {
      var overrides = readOverrides();
      var current = mergeValues(overrides);
      for (var entry : settings.entrySet()) {
        String name = entry.getKey();
        String value = entry.getValue();
        if (name == null || value == null || !current.containsKey(name) || definitions.findSecret(name) != null) {
          throw new ProblemException(CommonProblems.INVALID_REQUEST);
        }
        SettingDefinition definition = definitions.findDeclared(name);
        if (definition != null) {
          definition.rules().validate(definition.name(), definition.valueType(), value);
        }
        validateValue(name, value);
        current.put(name, value);
      }
      validateChanges(Set.copyOf(settings.keySet()), new Snapshot(current, configuredSecrets(overrides)));
      for (var entry : settings.entrySet()) {
        String name = entry.getKey();
        Setting existing = overrides.get(name);
        if (existing != null) {
          overrides.put(name, new Setting(existing.getName(), entry.getValue()));
          entityManager.updateById(overrides.get(name));
        }
        else {
          overrides.put(name, new Setting(name, entry.getValue()));
          entityManager.persist(overrides.get(name));
        }
      }
      return snapshot(overrides);
    });
    onUpdate();
  }

  SettingDefinition requireSecret(String name) {
    SettingDefinition definition = definitions.findSecret(name);
    if (definition == null || !name.equals(definition.name())) {
      throw new ProblemException(CommonProblems.INVALID_REQUEST);
    }
    return definition;
  }

  /**
   * 保存已通过后台身份确认的敏感设置；null 表示显式清除。
   */
  synchronized void changeSecret(String name, @Nullable String value) {
    SettingDefinition definition = requireSecret(name);
    if (value != null) {
      if (value.isEmpty() || value.length() > SecretSettingsCipher.MAX_VALUE_BYTES
              || value.getBytes(StandardCharsets.UTF_8).length > SecretSettingsCipher.MAX_VALUE_BYTES) {
        throw new ProblemException(CommonProblems.INVALID_REQUEST);
      }
      definition.rules().validate(name, definition.valueType(), value);
      validateValue(name, value);
    }
    snapshot = transaction.execute(status -> {
      var overrides = readOverrides();
      Set<String> configured = configuredSecrets(overrides);
      if (value == null) {
        configured.remove(name);
      }
      else {
        configured.add(name);
      }
      validateChanges(Set.of(name), new Snapshot(mergeValues(overrides), configured));
      Setting existing = overrides.get(name);
      if (value == null) {
        if (existing != null) {
          entityManager.delete(Setting.class, existing.getName());
          overrides.remove(name);
        }
      }
      else {
        String encrypted;
        try {
          encrypted = cipher().encrypt(name, value);
        }
        catch (IllegalStateException ex) {
          throw ProblemException.of(CommonProblems.INTERNAL_ERROR, "setting.secret.unavailable");
        }
        var saved = new Setting(existing == null ? name : existing.getName(), encrypted);
        if (existing == null) {
          entityManager.persist(saved);
        }
        else {
          entityManager.updateById(saved);
        }
        overrides.put(name, saved);
      }
      return snapshot(overrides);
    });
    onUpdate();
  }

  private void validateChanges(Set<String> names, Snapshot proposed) {
    for (SettingPolicy policy : policies) {
      policy.validateChanges(names, proposed);
    }
  }

  private SecretSettingsCipher cipher() {
    try {
      return SecretSettingsCipher.load(keyFile == null ? SecretSettingsCipher.configuredKeyFile() : Path.of(keyFile));
    }
    catch (IllegalArgumentException ex) {
      throw new IllegalStateException("敏感设置或密钥不可用");
    }
  }

  private Map<String, Setting> readOverrides() {
    var overrides = new TreeMap<String, Setting>();
    for (Setting setting : entityManager.find(Setting.class)) {
      overrides.put(setting.getName(), setting);
    }
    for (Setting setting : List.copyOf(overrides.values())) {
      String name = setting.getName();
      SettingDefinition definition = definitions.findDeclared(name);
      String declaredName = definition == null ? null : definition.name();
      if (definition != null && definition.secret() && !name.equals(declaredName) && overrides.containsKey(declaredName)) {
        throw new IllegalStateException("敏感设置存在多个大小写变体: " + declaredName);
      }
      if (declaredName != null && !declaredName.equals(name) && !overrides.containsKey(declaredName)) {
        overrides.put(declaredName, overrides.remove(name));
      }
    }
    return overrides;
  }

  private Map<String, String> mergeValues(Map<String, Setting> overrides) {
    var values = new TreeMap<String, String>();
    for (SettingDefinition definition : definitions.entries()) {
      values.put(definition.name(), definition.defaultValue());
    }
    overrides.forEach((name, setting) -> {
      if (definitions.findSecret(name) == null) {
        values.put(name, setting.getValue());
      }
    });
    return values;
  }

  private Snapshot snapshot(Map<String, Setting> overrides) {
    return new Snapshot(Collections.unmodifiableMap(mergeValues(overrides)), Set.copyOf(configuredSecrets(overrides)));
  }

  private Set<String> configuredSecrets(Map<String, Setting> overrides) {
    var configured = new HashSet<String>();
    overrides.forEach((name, setting) -> {
      if (definitions.findSecret(name) != null && storedValue(overrides, name) != null) {
        configured.add(name);
      }
    });
    return configured;
  }

  private static @Nullable String storedValue(Map<String, Setting> overrides, String name) {
    Setting setting = overrides.get(name);
    String value = setting == null ? null : setting.getValue();
    return value == null || value.isEmpty() ? null : value;
  }

  private record Snapshot(Map<String, String> values, Set<String> configured) implements SettingPolicy.Values {

    @Override
    public @Nullable String value(String name) {
      return values.get(name);
    }

    @Override
    public boolean configured(String name) {
      return configured.contains(name);
    }
  }

  private void validateValue(String name, @Nullable String value) {
    for (SettingPolicy policy : policies) {
      policy.validateValue(name, value);
    }
  }

  private static boolean isPublic(@Nullable SettingDefinition definition) {
    return definition != null && definition.open() && !definition.secret();
  }

  private SettingView settingView(String name, @Nullable String value, Locale locale, Set<String> configured) {
    SettingDefinition definition = definitions.find(name);
    if (definition == null) {
      return new SettingView(name, value, false, false, null, null, null, SettingValueType.string, List.of(), null, List.of());
    }
    String enumType = definition.enumType();
    List<SettingEnumType.Option> options = enumType == null ? List.of()
            : SettingEnumType.choices(enumType).stream().map(choice -> choice.option(locale)).toList();
    return new SettingView(name, value, isPublic(definition), definition.secret(),
            definition.secret() ? configured.contains(name) : null, definition.label(), definition.description(), definition.valueType(),
            definition.rules().allowedValues(), enumType, options);
  }

  private void onUpdate() {
    settingsPropertySource.updateCache();
    eventPublisher.publishEvent(new SettingsUpdatedEvent(this));
  }

  /**
   * 分页查询设置项。
   *
   * @param name 设置项名称（支持模糊匹配），可为 null
   * @param pageable 分页参数
   * @return 包含设置项列表的分页对象
   */
  public Pagination<SettingView> querySettings(@Nullable String name, Pageable pageable) {
    return querySettings(name, null, pageable);
  }

  /**
   * 按命名空间及设置键或显示名称分页查询配置。空分组表示全部配置，点号表示无命名空间的配置。
   */
  public Pagination<SettingView> querySettings(@Nullable String name, @Nullable String group, Pageable pageable) {
    return querySettings(name, group, pageable, Locale.SIMPLIFIED_CHINESE);
  }

  public Pagination<SettingView> querySettings(@Nullable String name, @Nullable String group, Pageable pageable, Locale locale) {
    List<SettingView> matches = listSettings(name, group, locale);
    int total = matches.size();
    int size = pageable.pageSize();
    int current = pageable.pageNumber();
    int from = (int) Math.min(total, (long) (current - 1) * size);
    int to = (int) Math.min(total, (long) from + size);
    int pages = total == 0 ? 0 : (total - 1) / size + 1;
    return new Pagination<>(pages, total, size, current, matches.subList(from, to));
  }

  /**
   * 按命名空间及设置键或显示名称查询配置。省略分组时跨组查询，点号表示无命名空间的配置。
   */
  public List<SettingView> listSettings(@Nullable String name, @Nullable String group) {
    return listSettings(name, group, Locale.SIMPLIFIED_CHINESE);
  }

  public List<SettingView> listSettings(@Nullable String name, @Nullable String group, Locale locale) {
    String search = name == null ? "" : name.toLowerCase(Locale.ROOT);
    Snapshot current = snapshot;
    return current.values().entrySet().stream()
            .filter(entry -> group == null || group.isEmpty() || group.equals(settingGroup(entry.getKey())))
            .filter(entry -> matchesSetting(entry.getKey(), search))
            .map(entry -> settingView(entry.getKey(), entry.getValue(), locale, current.configured())).toList();
  }

  private boolean matchesSetting(String key, String search) {
    if (key.toLowerCase(Locale.ROOT).contains(search)) {
      return true;
    }
    SettingDefinition definition = definitions.find(key);
    String label = definition == null ? null : definition.label();
    return label != null && label.toLowerCase(Locale.ROOT).contains(search);
  }

  @Unmodifiable
  public List<SettingGroup> settingGroups() {
    return settingGroups;
  }

  private List<SettingGroup> createSettingGroups(Set<String> names) {
    var counts = new TreeMap<String, Integer>();
    for (String name : names) {
      counts.merge(settingGroup(name), 1, Integer::sum);
    }
    return counts.entrySet().stream().map(entry -> {
      String group = entry.getKey();
      return new SettingGroup(group, entry.getValue(), definitions.groupName(group), definitions.groupDescription(group));
    }).toList();
  }

  static String settingGroup(String name) {
    int separator = name.indexOf('.');
    // 点号表示没有命名空间的历史配置。
    return separator > 0 ? name.substring(0, separator) : ".";
  }

  // ------------------------------------------------------------------------
  // Implementation EnumerablePropertySource
  // ------------------------------------------------------------------------

  private static final class SettingsPropertySource extends EnumerablePropertySource<SettingService> {

    private volatile Map<String, String> settingsMap = Collections.emptyMap();

    private volatile Map<String, String> publicSettingsMap = Collections.emptyMap();

    public SettingsPropertySource(String name, SettingService source) {
      super(name, source);
    }

    public synchronized void updateCache() {
      var settingsMap = new HashMap<String, String>();
      var publicSettingsMap = new HashMap<String, String>();
      for (var entry : source.snapshot.values().entrySet()) {
        String name = entry.getKey();
        if (source.definitions.findSecret(name) != null) {
          continue;
        }
        settingsMap.put(name, entry.getValue());
        if (isPublic(source.definitions.find(name))) {
          publicSettingsMap.put(name, entry.getValue());
        }
      }

      this.settingsMap = Collections.unmodifiableMap(settingsMap);
      this.publicSettingsMap = Collections.unmodifiableMap(publicSettingsMap);

      List<Object> settingBindingBeans = source.beanFactory.getAnnotatedBeans(SettingBinding.class);
      for (Object settingBindingBean : settingBindingBeans) {
        resolveBinding(settingBindingBean);
      }
    }

    @Override
    public synchronized @Nullable String getProperty(String name) {
      return settingsMap.get(name);
    }

    @Override
    public synchronized boolean containsProperty(String name) {
      return settingsMap.containsKey(name);
    }

    @Override
    public synchronized String[] getPropertyNames() {
      return StringUtils.toStringArray(settingsMap.keySet());
    }

    private void resolveBinding(Object bean) {
      Class<?> beanClass = bean.getClass();
      String prefix = getPrefix(beanClass);
      var conversionService = source.environment.getConversionService();
      for (BeanProperty property : BeanMetadata.forClass(beanClass).getPropertyList()) {
        String key = getKey(prefix, property);
        String value = getProperty(key);
        if (value != null) {
          property.setValue(bean, value, conversionService);
        }
      }
    }

    private static String getPrefix(Class<?> beanClass) {
      SettingBinding annotation = beanClass.getAnnotation(SettingBinding.class);
      if (annotation != null) {
        return annotation.value();
      }
      return BlogConstant.BLANK;
    }

    private static String getKey(String prefix, BeanProperty field) {
      SettingBinding bindingOnField = field.getAnnotation(SettingBinding.class);
      if (bindingOnField != null) {
        if (bindingOnField.combine()) {
          return prefix + bindingOnField.value();
        }
        else {
          return bindingOnField.value();
        }
      }
      else {
        return prefix + field.getName();
      }
    }
  }

}
