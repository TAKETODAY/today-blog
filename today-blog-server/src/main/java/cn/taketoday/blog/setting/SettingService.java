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

import java.time.Instant;
import java.time.ZoneId;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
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
import infra.persistence.PropertyUpdateStrategy;
import infra.sql.init.dependency.DependsOnDatabaseInitialization;
import infra.stereotype.Service;
import infra.transaction.PlatformTransactionManager;
import infra.transaction.TransactionDefinition;
import infra.transaction.support.TransactionTemplate;
import infra.util.CollectionUtils;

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

  private static final PropertyUpdateStrategy METADATA_UPDATE = (entity, property) ->
          switch (property.getName()) {
            case "description", "valueType", "updateAt" -> true;
            default -> false;
          };

  private static final PropertyUpdateStrategy VALUE_UPDATE = (entity, property) ->
          switch (property.getName()) {
            case "value", "open", "updateAt" -> property.getValue(entity) != null;
            default -> false;
          };

  private final BeanFactory beanFactory;

  private final SettingDefinitions definitions = new SettingDefinitions();

  private final EntityManager entityManager;

  private final TransactionTemplate transaction;

  private final ConfigurableEnvironment environment;

  private final ApplicationEventPublisher eventPublisher;

  private final SettingsPropertySource settingsPropertySource = new SettingsPropertySource("settingsMap", this);

  private final List<SettingGroup> settingGroups;

  private volatile Map<String, Setting> storedSettings;

  public SettingService(BeanFactory beanFactory, ConfigurableEnvironment environment, ApplicationEventPublisher eventPublisher,
          EntityManager entityManager, PlatformTransactionManager transactionManager) {
    this.beanFactory = beanFactory;
    this.environment = environment;
    this.eventPublisher = eventPublisher;
    this.entityManager = entityManager;
    this.transaction = new TransactionTemplate(transactionManager);
    // 配置独立提交，避免外层业务回滚后内存仍保留未提交的设置。
    transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    this.storedSettings = transaction.execute(status -> {
      for (SettingDefinition definition : definitions.entries()) {
        Setting initial = definition.initialSetting();
        validateSetting(initial);
        Setting existing = entityManager.findById(Setting.class, definition.name());
        if (existing == null) {
          entityManager.persist(initial);
        }
        else if (!Objects.equals(existing.getDescription(), definition.description())
                || existing.getValueType() != definition.valueType()) {
          existing.setDescription(definition.description());
          existing.setValueType(definition.valueType());
          // 显式保留更新时间，避免数据库自动更新时间戳。
          entityManager.updateById(existing, METADATA_UPDATE);
        }
      }
      return readSettings();
    });
    this.settingGroups = createSettingGroups(storedSettings.keySet());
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

  Map<String, String> storedValues(String prefix) {
    var values = new HashMap<String, String>();
    storedSettings.forEach((name, setting) -> {
      if (name.startsWith(prefix) && setting.getValue() != null) {
        values.put(name, setting.getValue());
      }
    });
    return values;
  }

  public boolean hasSetting(@Nullable String name) {
    return name != null && storedSettings.containsKey(name);
  }

  @Unmodifiable
  public Map<String, String> publicSettings() {
    return settingsPropertySource.publicSettingsMap;
  }

  /**
   * @since 3.3
   */
  public List<Setting> settings() {
    return listSettings();
  }

  /**
   * @since 3.2
   */
  public void update(Setting setting) {
    update(List.of(setting));
  }

  public void update(Map<String, String> settingsMap) {
    if (CollectionUtils.isNotEmpty(settingsMap)) {
      update(settingsMap.entrySet().stream().map(entry -> new Setting(entry.getKey(), entry.getValue())).toList());
    }
  }

  /**
   * @since 3.2
   */
  public synchronized void update(List<Setting> settings) {
    if (settings.isEmpty()) {
      return;
    }
    storedSettings = transaction.execute(status -> {
      var current = readSettings();
      boolean smtpChanged = false;
      for (Setting setting : settings) {
        String name = setting.getName();
        Setting existing = name == null ? null : current.get(name);
        if (existing == null) {
          throw new ProblemException(CommonProblems.INVALID_REQUEST);
        }
        Setting merged = copySetting(existing);
        String value = setting.getValue();
        if (value != null) {
          SettingDefinition definition = definitions.find(name);
          // 继续校验历史数据中使用不同大小写保存的语言和 SMTP 设置。
          if (definition == null && (SITE_LOCALE.equalsIgnoreCase(name) || MailSettings.isPrivate(name))) {
            definition = definitions.find(name.toLowerCase(Locale.ROOT));
          }
          if (definition != null) {
            definition.rules().validate(definition.name(), definition.valueType(), value);
          }
          merged.setValue(value);
        }
        if (setting.getOpen() != null) {
          merged.setOpen(setting.getOpen());
        }
        validateSetting(merged);
        Setting changed = new Setting(name, value);
        changed.setOpen(setting.getOpen());
        changed.setUpdateAt(Instant.now());
        entityManager.updateById(changed, VALUE_UPDATE);
        current.put(name, merged);
        smtpChanged |= MailSettings.isPrivate(name);
      }
      if (smtpChanged) {
        MailSettings.validateCredentials(current);
      }
      return readSettings();
    });
    onUpdate();
  }

  private Map<String, Setting> readSettings() {
    var settings = new TreeMap<String, Setting>();
    for (Setting setting : entityManager.find(Setting.class)) {
      settings.put(setting.getName(), setting);
    }
    return settings;
  }

  private static Setting copySetting(Setting setting) {
    Setting copy = new Setting(setting.getName(), setting.getValue());
    copy.setOpen(setting.getOpen());
    copy.setDescription(setting.getDescription());
    copy.setValueType(setting.getValueType());
    copy.setUpdateAt(setting.getUpdateAt());
    return copy;
  }

  private static void validateSetting(Setting setting) {
    String name = setting.getName();
    String value = setting.getValue();
    if (MailSettings.isPrivate(name)) {
      MailSettings.validate(setting);
      return;
    }
    if (SITE_TIME_ZONE.equalsIgnoreCase(name)) {
      if (value == null || !SITE_TIME_ZONES.contains(value)) {
        throw ProblemException.of(CommonProblems.INVALID_REQUEST, "setting.site_timezone.invalid");
      }
    }
    else if (!SITE_LOCALE.equalsIgnoreCase(name)) {
      return;
    }
    if (Boolean.FALSE.equals(setting.getOpen())) {
      throw ProblemException.of(CommonProblems.INVALID_REQUEST, "setting.site_display.public_required");
    }
  }

  private List<Setting> listSettings() {
    return storedSettings.values().stream().map(setting -> {
      Setting copy = copySetting(setting);
      if (MailSettings.isPassword(copy.getName())) {
        copy.setValue("");
      }
      if (MailSettings.isPrivate(copy.getName())) {
        copy.setOpen(false);
      }
      return copy;
    }).toList();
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
  public Pagination<Setting> querySettings(@Nullable String name, Pageable pageable) {
    return querySettings(name, null, pageable);
  }

  /**
   * 按命名空间和名称分页查询配置。空分组表示全部配置，点号表示无命名空间的配置。
   */
  public Pagination<Setting> querySettings(@Nullable String name, @Nullable String group, Pageable pageable) {
    return querySettings(name, group, pageable, Locale.SIMPLIFIED_CHINESE);
  }

  public Pagination<Setting> querySettings(@Nullable String name, @Nullable String group, Pageable pageable, Locale locale) {
    List<Setting> matches = listSettings(name, group, locale);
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
  public List<Setting> listSettings(@Nullable String name, @Nullable String group) {
    return listSettings(name, group, Locale.SIMPLIFIED_CHINESE);
  }

  public List<Setting> listSettings(@Nullable String name, @Nullable String group, Locale locale) {
    String search = name == null ? "" : name.toLowerCase(Locale.ROOT);
    return listSettings().stream()
            .filter(setting -> group == null || group.isEmpty() || group.equals(settingGroup(setting.getName())))
            .filter(setting -> setting.getName().toLowerCase(Locale.ROOT).contains(search))
            .map(setting -> {
              if (setting.getValueType() == SettingValueType.enumeration) {
                SettingDefinition definition = definitions.find(setting.getName());
                if (definition != null) {
                  setting.setAllowedValues(definition.rules().allowedValues());
                  String enumType = definition.enumType();
                  if (enumType != null) {
                    setting.setEnumType(enumType);
                    setting.setEnumOptions(SettingEnumType.choices(enumType).stream()
                            .map(choice -> choice.option(locale)).toList());
                  }
                }
              }
              return setting;
            }).toList();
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
      for (Setting setting : source.listSettings()) {
        if (MailSettings.isPassword(setting.getName())) {
          continue;
        }
        settingsMap.put(setting.getName(), setting.getValue());
        if (Boolean.TRUE.equals(setting.getOpen())) {
          publicSettingsMap.put(setting.getName(), setting.getValue());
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
