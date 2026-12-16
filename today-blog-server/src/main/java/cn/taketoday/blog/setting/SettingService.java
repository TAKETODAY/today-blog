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

import java.time.ZoneId;
import java.util.Collections;
import java.util.HashMap;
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

  private static final Set<String> SITE_TIME_ZONES = ZoneId.getAvailableZoneIds();

  private final BeanFactory beanFactory;

  private final SettingDefinitions definitions = new SettingDefinitions();

  private final EntityManager entityManager;

  private final TransactionTemplate transaction;

  private final ConfigurableEnvironment environment;

  private final ApplicationEventPublisher eventPublisher;

  private final SettingsPropertySource settingsPropertySource = new SettingsPropertySource("settingsMap", this);

  private final List<SettingGroup> settingGroups;

  private volatile Map<String, String> effectiveValues;

  public SettingService(BeanFactory beanFactory, ConfigurableEnvironment environment, ApplicationEventPublisher eventPublisher,
          EntityManager entityManager, PlatformTransactionManager transactionManager) {
    this.beanFactory = beanFactory;
    this.environment = environment;
    this.eventPublisher = eventPublisher;
    this.entityManager = entityManager;
    this.transaction = new TransactionTemplate(transactionManager);
    // 配置独立提交，避免外层业务回滚后内存仍保留未提交的设置。
    transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    for (SettingDefinition definition : definitions.entries()) {
      validateValue(definition.name(), definition.defaultValue());
    }
    this.effectiveValues = mergeValues(readOverrides());
    this.settingGroups = createSettingGroups(effectiveValues.keySet());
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

  Map<String, String> effectiveValues(String prefix) {
    var values = new HashMap<String, String>();
    effectiveValues.forEach((name, value) -> {
      if (name.startsWith(prefix) && value != null) {
        values.put(name, value);
      }
    });
    return values;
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

  /**
   * 校验并原子保存一批配置值。未声明的键只有在数据库已存在时才允许修改。
   */
  public synchronized void update(Map<String, String> settings) {
    if (settings.isEmpty()) {
      return;
    }
    effectiveValues = transaction.execute(status -> {
      var overrides = readOverrides();
      var current = mergeValues(overrides);
      boolean smtpChanged = false;
      for (var entry : settings.entrySet()) {
        String name = entry.getKey();
        String value = entry.getValue();
        if (name == null || value == null || !current.containsKey(name)) {
          throw new ProblemException(CommonProblems.INVALID_REQUEST);
        }
        SettingDefinition definition = definitions.find(name);
        // 继续校验历史数据中使用不同大小写保存的语言和 SMTP 设置。
        if (definition == null && (SITE_LOCALE.equalsIgnoreCase(name) || MailSettings.isPrivate(name))) {
          definition = definitions.find(name.toLowerCase(Locale.ROOT));
        }
        if (definition != null) {
          definition.rules().validate(definition.name(), definition.valueType(), value);
        }
        validateValue(name, value);
        current.put(name, value);
        smtpChanged |= MailSettings.isPrivate(name);
      }
      if (smtpChanged) {
        MailSettings.validateCredentials(current);
      }
      for (var entry : settings.entrySet()) {
        String name = entry.getKey();
        Setting existing = overrides.get(name);
        if (existing != null) {
          entityManager.updateById(new Setting(existing.getName(), entry.getValue()));
        }
        else {
          entityManager.persist(new Setting(name, entry.getValue()));
        }
      }
      return current;
    });
    onUpdate();
  }

  private Map<String, Setting> readOverrides() {
    var overrides = new TreeMap<String, Setting>();
    var declaredNames = new TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER);
    for (SettingDefinition definition : definitions.entries()) {
      declaredNames.put(definition.name(), definition.name());
    }
    for (Setting setting : entityManager.find(Setting.class)) {
      overrides.put(setting.getName(), setting);
    }
    // 旧表可能以不同的大小写保存了已声明的键，保留原来的数据库主键。
    for (Setting setting : List.copyOf(overrides.values())) {
      String name = setting.getName();
      String declaredName = declaredNames.get(name);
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
    overrides.forEach((name, setting) -> values.put(name, setting.getValue()));
    return values;
  }

  private static void validateValue(String name, @Nullable String value) {
    if (MailSettings.isPrivate(name)) {
      MailSettings.validate(name, value);
    }
    else if (SITE_TIME_ZONE.equalsIgnoreCase(name) && (value == null || !SITE_TIME_ZONES.contains(value))) {
      throw ProblemException.of(CommonProblems.INVALID_REQUEST, "setting.site_timezone.invalid");
    }
  }

  private static boolean isPublic(String name, @Nullable SettingDefinition definition) {
    return definition != null && definition.open() && !MailSettings.isPrivate(name);
  }

  private SettingView settingView(String name, @Nullable String value, Locale locale) {
    SettingDefinition definition = definitions.find(name);
    if (MailSettings.isPassword(name)) {
      value = "";
    }
    if (definition == null) {
      return new SettingView(name, value, false, null, SettingValueType.string, List.of(), null, List.of());
    }
    String enumType = definition.enumType();
    List<SettingEnumType.Option> options = enumType == null ? List.of()
            : SettingEnumType.choices(enumType).stream().map(choice -> choice.option(locale)).toList();
    return new SettingView(name, value, isPublic(name, definition), definition.description(), definition.valueType(),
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
   * 按命名空间和名称分页查询配置。空分组表示全部配置，点号表示无命名空间的配置。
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
   * 按命名空间和名称查询完整配置列表。省略分组时跨组查询，点号表示无命名空间的配置。
   */
  public List<SettingView> listSettings(@Nullable String name, @Nullable String group) {
    return listSettings(name, group, Locale.SIMPLIFIED_CHINESE);
  }

  public List<SettingView> listSettings(@Nullable String name, @Nullable String group, Locale locale) {
    String search = name == null ? "" : name.toLowerCase(Locale.ROOT);
    return effectiveValues.entrySet().stream()
            .filter(entry -> group == null || group.isEmpty() || group.equals(settingGroup(entry.getKey())))
            .filter(entry -> entry.getKey().toLowerCase(Locale.ROOT).contains(search))
            .map(entry -> settingView(entry.getKey(), entry.getValue(), locale)).toList();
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
      for (var entry : source.effectiveValues.entrySet()) {
        String name = entry.getKey();
        if (MailSettings.isPassword(name)) {
          continue;
        }
        settingsMap.put(name, entry.getValue());
        if (isPublic(name, source.definitions.find(name))) {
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
