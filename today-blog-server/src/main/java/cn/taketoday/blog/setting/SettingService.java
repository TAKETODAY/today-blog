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
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Stream;

import cn.taketoday.blog.BlogConstant;
import cn.taketoday.blog.problem.CommonProblems;
import cn.taketoday.blog.problem.ProblemException;
import cn.taketoday.blog.service.Queries;
import infra.beans.BeanMetadata;
import infra.beans.BeanProperty;
import infra.beans.factory.BeanFactory;
import infra.beans.factory.annotation.Qualifier;
import infra.context.ApplicationEventPublisher;
import infra.context.MessageSource;
import infra.context.annotation.ImportRuntimeHints;
import infra.core.env.ConfigurableEnvironment;
import infra.lang.Unmodifiable;
import infra.persistence.EntityManager;
import infra.persistence.PropertyUpdateStrategy;
import infra.sql.init.dependency.DependsOnDatabaseInitialization;
import infra.stereotype.Service;
import infra.transaction.PlatformTransactionManager;
import infra.transaction.TransactionDefinition;
import infra.transaction.support.TransactionTemplate;
import infra.util.StringUtils;

/**
 * 管理博客设置，启动时补齐设置记录，并在更新提交后刷新缓存和配置绑定。
 * 常规读取接口不返回已保存的敏感值。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 2019-03-16 21:13
 */
@Service
@DependsOnDatabaseInitialization
@ImportRuntimeHints(SettingDefinitions.Hints.class)
public class SettingService implements SettingValueProvider {

  /**
   * 站点默认语言的设置键。
   */
  public static final String SITE_LOCALE = "site.locale";

  /**
   * 站点默认时区的设置键。
   */
  public static final String SITE_TIME_ZONE = "site.timezone";

  private final BeanFactory beanFactory;

  private final SettingDefinitions definitions = SettingDefinitions.forDefaults();

  private final EntityManager entityManager;

  private final TransactionTemplate transaction;

  private final ConfigurableEnvironment environment;

  private final @Nullable String keyFile;

  private final List<SettingPolicy> policies;

  private final ApplicationEventPublisher eventPublisher;

  private final MessageSource messages;

  private final SettingsCache settingsCache = new SettingsCache();

  private volatile Snapshot snapshot;

  /**
   * 加载设置定义，补齐数据库中的设置记录，初始化缓存与配置绑定。
   *
   * @param beanFactory 用于查找带有 {@link SettingBinding} 的 Bean
   * @param environment 用于读取密钥文件路径和获取配置绑定所需的类型转换服务
   * @param eventPublisher 设置加载或更新后的事件发布器
   * @param entityManager 用于读取和保存数据库中的设置
   * @param transactionManager 用于独立提交设置更新的事务管理器
   * @param policies 设置值及跨设置项约束的校验策略
   * @param messages 设置选项的消息源
   */
  public SettingService(BeanFactory beanFactory, ConfigurableEnvironment environment, ApplicationEventPublisher eventPublisher,
          EntityManager entityManager, PlatformTransactionManager transactionManager, List<SettingPolicy> policies,
          @Qualifier(SettingMessageSourceConfiguration.BEAN_NAME) MessageSource messages) {
    this.beanFactory = beanFactory;
    this.environment = environment;
    // 密钥文件路径仅从部署配置读取。
    this.keyFile = environment.getProperty("settings.secret.key-file");
    this.policies = List.copyOf(policies);
    this.eventPublisher = eventPublisher;
    this.messages = messages;
    this.entityManager = entityManager;
    this.transaction = new TransactionTemplate(transactionManager);
    // 配置独立提交，避免外层业务回滚后内存仍保留未提交的设置。
    transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    for (SettingDefinition definition : definitions.entries()) {
      validateValue(definition.name(), definition.defaultValue());
    }
    this.snapshot = transaction.execute(status -> initializeSettings());
    onUpdate();
  }

  /**
   * 获取当前生效的非敏感设置，包括公开和仅供内部使用的设置。
   *
   * @return 不可修改的设置键值快照，部分历史设置的值可能为 {@code null}
   * @see #publicSettings()
   */
  @Unmodifiable
  public Map<String, String> getSettingsMap() {
    return settingsCache.settingsMap;
  }

  /**
   * 按设置键读取当前生效的值。
   *
   * @param id 设置键，区分大小写
   * @return 生效值；键不存在或其值为 {@code null} 时返回 {@code null}
   */
  @Override
  public @Nullable String getSettingValue(String id) {
    SettingDefinition definition = definitions.find(id);
    if (definition != null && definition.secret()) {
      SettingEntity setting = entityManager.findById(SettingEntity.class, id);
      String encrypted = setting == null ? null : setting.getValue();
      if (encrypted != null && encrypted.isEmpty()) {
        encrypted = null;
      }
      if (encrypted == null) {
        return null;
      }
      if (!SecretSettingsCipher.hasEnvelope(encrypted)) {
        throw new IllegalStateException("敏感设置需要迁移");
      }
      return cipher().decrypt(id, encrypted);
    }
    return settingsCache.settingsMap.get(id);
  }

  @Override
  public synchronized <T> @Nullable T readConsistently(Function<SettingValueProvider, @Nullable T> reader) {
    return reader.apply(this);
  }

  /**
   * 查询设置项，使用简体中文显示枚举选项。
   *
   * @param name 设置键或显示名称的搜索词，不区分大小写；{@code null} 或空字符串表示不限
   * @param group 分组键；{@code null} 或空字符串表示全部分组，{@code "."} 表示无命名空间的设置
   * @return 不可修改的设置项列表，排序规则见 {@link #listSettings(String, String, Locale)}
   * @see #listSettings(String, String, Locale)
   */
  public List<SettingView> listSettings(@Nullable String name, @Nullable String group) {
    return listSettings(name, group, Locale.SIMPLIFIED_CHINESE);
  }

  /**
   * 按分组和搜索词查询设置项。敏感设置仅提供是否已设置的状态，不返回已保存的值。
   *
   * @param name 按设置键或显示名称进行不区分大小写的子串匹配；{@code null} 或空字符串表示不限
   * @param group 分组键；{@code null} 或空字符串表示全部分组，{@code "."} 表示无命名空间的设置
   * @param locale 枚举选项名称和说明使用的语言区域
   * @return 不可修改的设置项列表。指定分组时按组内声明顺序排列，未声明的设置项按设置键排在末尾；
   * 未指定分组时按设置键排序。无匹配项时返回空列表
   */
  public List<SettingView> listSettings(@Nullable String name, @Nullable String group, Locale locale) {
    String search = name == null ? "" : name.toLowerCase(Locale.ROOT);
    Snapshot current = snapshot;
    return orderedSettingKeys(current, group)
            .filter(key -> matchesSetting(key, search))
            .map(key -> settingView(key, current, locale))
            .toList();
  }

  private Stream<String> orderedSettingKeys(Snapshot current, @Nullable String group) {
    var keys = current.values().keySet().stream();
    if (!StringUtils.hasText(group)) {
      return keys;
    }
    var declared = definitions.entries(group).stream().map(SettingDefinition::name);
    var legacy = keys.filter(key -> group.equals(SettingDefinitions.settingGroup(key)))
            .filter(key -> definitions.find(key) == null);
    return Stream.concat(declared, legacy);
  }

  /**
   * 获取可对外公开的生效设置。只有定义为公开且非敏感的设置才会包含在内。
   *
   * @return 不可修改的公开设置键值快照
   */
  @Unmodifiable
  public Map<String, String> publicSettings() {
    return settingsCache.publicSettingsMap;
  }

  /**
   * 列出所有分组的设置项，使用简体中文显示枚举选项。
   *
   * @return 按设置键排序的不可修改列表
   * @since 3.3
   */
  public List<SettingView> settings() {
    return listSettings(null, null);
  }

  /**
   * 获取初始化时按命名空间划分的设置分组，包含分组名称、说明和设置项数量。
   *
   * @return 按分组声明顺序排列的不可修改列表；无命名空间的设置归入 {@code "."} 组
   */
  @Unmodifiable
  public List<SettingGroup> settingGroups() {
    return definitions.groups();
  }

  /**
   * 校验并保存单个非敏感设置，提交成功后刷新缓存和配置绑定。
   *
   * @param name 要更新的设置键
   * @param value 要保存的字符串值
   * @throws ProblemException 如果键或值为 {@code null}、键未知或属于敏感设置，或者新值未通过校验
   * @see #update(Map)
   */
  public synchronized void update(String name, @Nullable String value) {
    if (name == null || value == null) {
      throw new ProblemException(CommonProblems.INVALID_REQUEST);
    }
    update(Map.of(name, value));
  }

  /**
   * 在同一个独立事务中校验并保存一批非敏感设置，提交成功后刷新缓存和配置绑定，并发布
   * {@link SettingsUpdatedEvent}。未声明的键只有在已存在于数据库中时才允许修改。
   *
   * @param settings 要保存的设置键值对；空映射不执行更新
   * @throws ProblemException 如果包含 {@code null} 键或值、未知键或敏感设置，或者更新后的配置未通过校验
   */
  public synchronized void update(Map<String, @Nullable String> settings) {
    if (settings.isEmpty()) {
      return;
    }
    snapshot = transaction.execute(status -> saveSettings(settings, snapshot, false));
    onUpdate();
  }

  /**
   * 将非敏感设置恢复为声明的默认值。仅在预览中的当前值和默认值仍匹配时保存。
   */
  public synchronized void restoreDefault(String name, @Nullable String currentValue, @Nullable String defaultValue) {
    if (name == null) {
      throw new ProblemException(CommonProblems.INVALID_REQUEST);
    }
    SettingDefinition definition = definitions.find(name);
    if (definition == null || definition.secret()) {
      throw new ProblemException(CommonProblems.INVALID_REQUEST);
    }
    String declaredDefault = definition.defaultValue();
    snapshot = transaction.execute(status -> {
      var stored = readSettingsForUpdate();
      var current = snapshot(stored, configuredSecretKeys(stored));
      SettingEntity existing = stored.get(name);
      if (existing == null
              || !Objects.equals(currentValue, existing.getValue())
              || !Objects.equals(defaultValue, declaredDefault)) {
        throw ProblemException.of(CommonProblems.CONFLICT, "setting.restore_default.changed");
      }
      if (Objects.equals(currentValue, declaredDefault)) {
        return current;
      }
      return saveSettings(Collections.singletonMap(name, declaredDefault), current, true);
    });
    onUpdate();
  }

  private Snapshot saveSettings(Map<String, @Nullable String> settings, Snapshot current, boolean allowNull) {
    var proposed = proposeSettings(settings, current, allowNull);
    validateChanges(settings.keySet(), proposed);
    writeSettings(settings);
    return proposed;
  }

  private Snapshot proposeSettings(Map<String, @Nullable String> settings, Snapshot current, boolean allowNull) {
    if (settings.isEmpty()) {
      return current;
    }
    var values = new TreeMap<>(current.values());
    for (var entry : settings.entrySet()) {
      String name = entry.getKey();
      String value = entry.getValue();
      if (name == null || (!allowNull && value == null) || !values.containsKey(name) || definitions.findSecret(name) != null) {
        throw new ProblemException(CommonProblems.INVALID_REQUEST);
      }
      SettingDefinition definition = definitions.findDeclared(name);
      if (definition != null) {
        definition.rules().validate(definition.name(), definition.valueType(), value);
      }
      validateValue(name, value);
      values.put(name, value);
    }
    return new Snapshot(Collections.unmodifiableMap(values), current.configuredSecretKeys());
  }

  private void writeSettings(Map<String, @Nullable String> settings) {
    settings.forEach((name, value) -> updateStoredSetting(new SettingEntity(name, value)));
  }

  SettingDefinition requireSecret(String name) {
    SettingDefinition definition = definitions.findSecret(name);
    if (definition == null || !name.equals(definition.name())) {
      throw new ProblemException(CommonProblems.INVALID_REQUEST);
    }
    return definition;
  }

  /**
   * 在同一个事务内校验并保存普通设置及已通过身份确认的敏感设置。
   * 敏感设置的值为 {@code null} 时表示显式清除。
   */
  synchronized void updateWithSecrets(Map<String, @Nullable String> settings, Map<String, @Nullable String> secrets) {
    secrets.forEach(this::validateSecretValue);
    snapshot = transaction.execute(status -> {
      var stored = readSettingsForUpdate();
      Set<String> configuredSecretKeys = configuredSecretKeys(stored);
      for (var entry : secrets.entrySet()) {
        if (entry.getValue() == null) {
          configuredSecretKeys.remove(entry.getKey());
        }
        else {
          configuredSecretKeys.add(entry.getKey());
        }
      }
      var proposed = proposeSettings(settings, snapshot(stored, configuredSecretKeys), false);
      var names = new HashSet<>(settings.keySet());
      names.addAll(secrets.keySet());
      validateChanges(names, proposed);
      var encrypted = encryptSecrets(secrets);
      writeSettings(settings);
      writeSettings(encrypted);
      return proposed;
    });
    onUpdate();
  }

  private void validateSecretValue(String name, @Nullable String value) {
    SettingDefinition definition = requireSecret(name);
    if (value == null) {
      return;
    }
    if (value.isEmpty() || value.length() > SecretSettingsCipher.MAX_VALUE_BYTES
            || value.getBytes(StandardCharsets.UTF_8).length > SecretSettingsCipher.MAX_VALUE_BYTES) {
      throw new ProblemException(CommonProblems.INVALID_REQUEST);
    }
    definition.rules().validate(name, definition.valueType(), value);
    validateValue(name, value);
  }

  private Map<String, @Nullable String> encryptSecrets(Map<String, @Nullable String> secrets) {
    var encrypted = new TreeMap<String, @Nullable String>();
    try {
      SecretSettingsCipher cipher = null;
      for (var entry : secrets.entrySet()) {
        String value = entry.getValue();
        if (value == null) {
          encrypted.put(entry.getKey(), null);
        }
        else {
          if (cipher == null) {
            cipher = cipher();
          }
          encrypted.put(entry.getKey(), cipher.encrypt(entry.getKey(), value));
        }
      }
    }
    catch (IllegalStateException ex) {
      throw ProblemException.of(CommonProblems.INTERNAL_ERROR, "setting.secret.unavailable");
    }
    return encrypted;
  }

  private void updateStoredSetting(SettingEntity setting) {
    if (entityManager.updateById(setting, PropertyUpdateStrategy.always()) == 0
            && entityManager.findById(SettingEntity.class, setting.getName()) == null) {
      throw new IllegalStateException("Missing setting row: " + setting.getName());
    }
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

  private Snapshot initializeSettings() {
    Map<String, SettingEntity> stored = readSettingsForUpdate();
    for (SettingEntity setting : List.copyOf(stored.values())) {
      String name = setting.getName();
      SettingDefinition definition = definitions.findDeclared(name);
      if (definition == null || name.equals(definition.name())) {
        continue;
      }
      String declaredName = definition.name();
      if (stored.containsKey(declaredName)) {
        if (definition.secret()) {
          throw new IllegalStateException("敏感设置存在多个大小写变体: " + declaredName);
        }
        continue;
      }
      var renamed = new SettingEntity(declaredName, setting.getValue());
      entityManager.delete(SettingEntity.class, name);
      entityManager.persist(renamed);
      stored.remove(name);
      stored.put(declaredName, renamed);
    }
    for (SettingDefinition definition : definitions.entries()) {
      String name = definition.name();
      if (!stored.containsKey(name)) {
        var setting = new SettingEntity(name, definition.defaultValue());
        entityManager.persist(setting);
        stored.put(name, setting);
      }
    }
    return snapshot(stored, configuredSecretKeys(stored));
  }

  private Map<String, SettingEntity> readSettingsForUpdate() {
    return indexSettings(entityManager.find(SettingEntity.class, Queries.create(select -> select.setForUpdate(true))));
  }

  private static Map<String, SettingEntity> indexSettings(List<SettingEntity> settings) {
    var stored = new TreeMap<String, SettingEntity>();
    for (SettingEntity setting : settings) {
      stored.put(setting.getName(), setting);
    }
    return stored;
  }

  private Map<String, String> mergeValues(Map<String, SettingEntity> overrides) {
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

  private Snapshot snapshot(Map<String, SettingEntity> overrides, Set<String> configuredSecretKeys) {
    return new Snapshot(Collections.unmodifiableMap(mergeValues(overrides)), Set.copyOf(configuredSecretKeys));
  }

  private Set<String> configuredSecretKeys(Map<String, SettingEntity> overrides) {
    var keys = new HashSet<String>();
    overrides.forEach((name, setting) -> {
      if (definitions.findSecret(name) != null && storedValue(overrides, name) != null) {
        keys.add(name);
      }
    });
    return keys;
  }

  private static @Nullable String storedValue(Map<String, SettingEntity> overrides, String name) {
    SettingEntity setting = overrides.get(name);
    String value = setting == null ? null : setting.getValue();
    return value == null || value.isEmpty() ? null : value;
  }

  private record Snapshot(Map<String, String> values, Set<String> configuredSecretKeys)
          implements SettingPolicy.Values {

    @Override
    public @Nullable String get(String name) {
      return values.get(name);
    }

    @Override
    public boolean configured(String name) {
      return configuredSecretKeys.contains(name);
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

  private SettingView settingView(String name, Snapshot current, Locale locale) {
    SettingDefinition definition = definitions.find(name);
    String value = current.get(name);
    if (definition == null) {
      return new SettingView(name, value, false, false, null, null, null, SettingValueType.string,
              List.of(), null, List.of(), false, null);
    }
    String enumType = definition.enumType();
    List<SettingOption> options = enumType == null ? List.of()
            : SettingEnumType.choices(enumType).stream().map(choice -> settingOption(choice, locale)).toList();
    return new SettingView(name, value, isPublic(definition), definition.secret(),
            definition.secret() ? current.configured(name) : null, definition.label(), definition.description(), definition.valueType(),
            definition.rules().allowedValues(), enumType, options,
            !definition.secret(), definition.secret() ? null : definition.defaultValue());
  }

  private SettingOption settingOption(SettingEnumerable<String> enumerable, Locale locale) {
    String messageId = enumerable.getMessageId();
    return new SettingOption(enumerable.name(), enumerable.getValue(), messages.getMessage(messageId, null, locale),
            messages.getMessage(messageId + ".description", null, locale));
  }

  private void onUpdate() {
    settingsCache.updateCache();
    eventPublisher.publishEvent(new SettingsUpdatedEvent(this));
  }

  private boolean matchesSetting(String key, String search) {
    if (key.toLowerCase(Locale.ROOT).contains(search)) {
      return true;
    }
    SettingDefinition definition = definitions.find(key);
    String label = definition == null ? null : definition.label();
    return label != null && label.toLowerCase(Locale.ROOT).contains(search);
  }

  // ------------------------------------------------------------------------
  // Settings cache and binding
  // ------------------------------------------------------------------------

  private final class SettingsCache {

    private volatile Map<String, String> settingsMap = Collections.emptyMap();

    private volatile Map<String, String> publicSettingsMap = Collections.emptyMap();

    public void updateCache() {
      var settingsMap = new HashMap<String, String>();
      var publicSettingsMap = new HashMap<String, String>();
      for (var entry : snapshot.values().entrySet()) {
        String name = entry.getKey();
        if (definitions.findSecret(name) != null) {
          continue;
        }
        settingsMap.put(name, entry.getValue());
        if (isPublic(definitions.find(name))) {
          publicSettingsMap.put(name, entry.getValue());
        }
      }

      this.settingsMap = Collections.unmodifiableMap(settingsMap);
      this.publicSettingsMap = Collections.unmodifiableMap(publicSettingsMap);

      List<Object> settingBindingBeans = beanFactory.getAnnotatedBeans(SettingBinding.class);
      for (Object settingBindingBean : settingBindingBeans) {
        resolveBinding(settingBindingBean);
      }
    }

    private void resolveBinding(Object bean) {
      Class<?> beanClass = bean.getClass();
      String prefix = getPrefix(beanClass);
      var conversionService = environment.getConversionService();
      for (BeanProperty property : BeanMetadata.forClass(beanClass).getPropertyList()) {
        String key = getKey(prefix, property);
        String value = settingsMap.get(key);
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
