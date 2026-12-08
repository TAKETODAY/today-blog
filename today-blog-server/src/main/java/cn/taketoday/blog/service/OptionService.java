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

package cn.taketoday.blog.service;

import org.jspecify.annotations.Nullable;

import java.time.ZoneId;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import cn.taketoday.blog.BlogConstant;
import cn.taketoday.blog.ConfigBinding;
import cn.taketoday.blog.event.OptionsUpdateEvent;
import cn.taketoday.blog.model.Option;
import cn.taketoday.blog.problem.CommonProblems;
import cn.taketoday.blog.problem.ProblemException;
import cn.taketoday.blog.util.StringUtils;
import cn.taketoday.blog.web.Pageable;
import cn.taketoday.blog.web.Pagination;
import infra.beans.BeanMetadata;
import infra.beans.BeanProperty;
import infra.beans.factory.BeanFactory;
import infra.context.ApplicationEventPublisher;
import infra.core.env.ConfigurableEnvironment;
import infra.core.env.EnumerablePropertySource;
import infra.lang.Unmodifiable;
import infra.persistence.EntityManager;
import infra.persistence.annotation.EntityRef;
import infra.persistence.annotation.In;
import infra.persistence.annotation.Like;
import infra.persistence.annotation.OrderByClause;
import infra.stereotype.Service;
import infra.transaction.annotation.Transactional;
import infra.util.CollectionUtils;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 2019-03-16 21:13
 */
@Service
public class OptionService {

  public static final String SITE_LOCALE = "site.locale";

  public static final String SITE_TIME_ZONE = "site.timezone";

  private static final Set<String> SITE_TIME_ZONES = ZoneId.getAvailableZoneIds();

  private final BeanFactory beanFactory;

  private final EntityManager entityManager;

  private final ConfigurableEnvironment environment;

  private final ApplicationEventPublisher eventPublisher;

  private final OptionsPropertySource optionsPropertySource = new OptionsPropertySource("optionsMap", this);

  public OptionService(BeanFactory beanFactory, EntityManager entityManager,
          ConfigurableEnvironment environment, ApplicationEventPublisher eventPublisher) {
    this.beanFactory = beanFactory;
    this.entityManager = entityManager;
    this.environment = environment;
    this.eventPublisher = eventPublisher;
    environment.getPropertySources().addLast(optionsPropertySource);
    onUpdate();
  }

  /**
   * @since 3.2
   */
  public void persist(Option value) {
    validateSiteOption(value);
    entityManager.persist(value);
  }

  /**
   * @since 3.2
   */
  public void persist(List<Option> value) {
    value.forEach(OptionService::validateSiteOption);
    entityManager.persist(value);
  }

  @Unmodifiable
  public Map<String, String> getOptionsMap() {
    return optionsPropertySource.optionsMap;
  }

  public @Nullable String getOptionValue(String name) {
    return optionsPropertySource.optionsMap.get(name);
  }

  @Unmodifiable
  public Map<String, String> publicOptions() {
    return optionsPropertySource.publicOptionsMap;
  }

  /**
   * @since 3.3
   */
  public List<Option> options() {
    return listOptions();
  }

  /**
   * @since 3.2
   */
  public void update(Option option) {
    doUpdateDatabase(option);
    onUpdate();
  }

  @Transactional
  public void update(Map<String, String> optionsMap) {
    if (CollectionUtils.isNotEmpty(optionsMap)) {
      update(optionsMap.entrySet().stream().map(entry -> new Option(entry.getKey(), entry.getValue())).toList());
    }
  }

  /**
   * @since 3.2
   */
  @Transactional
  public void update(List<Option> options) {
    options.forEach(OptionService::validateSiteOption);
    options.forEach(entityManager::updateById);
    onUpdate();
  }

  private void doUpdateDatabase(Option option) {
    validateSiteOption(option);
    entityManager.updateById(option);
  }

  private static void validateSiteOption(Option option) {
    String name = option.getName();
    String value = option.getValue();
    if (SITE_LOCALE.equalsIgnoreCase(name)) {
      if (!"zh-CN".equals(value) && !"en-US".equals(value)) {
        throw ProblemException.of(CommonProblems.INVALID_REQUEST, "option.site_locale.invalid");
      }
    }
    else if (SITE_TIME_ZONE.equalsIgnoreCase(name)) {
      if (value == null || !SITE_TIME_ZONES.contains(value)) {
        throw ProblemException.of(CommonProblems.INVALID_REQUEST, "option.site_timezone.invalid");
      }
    }
    else {
      return;
    }
    if (Boolean.FALSE.equals(option.getOpen())) {
      throw ProblemException.of(CommonProblems.INVALID_REQUEST, "option.site_display.public_required");
    }
  }

  private List<Option> listOptions() {
    return entityManager.find(Option.class);
  }

  private void onUpdate() {
    optionsPropertySource.updateCache();
    eventPublisher.publishEvent(new OptionsUpdateEvent(this));
  }

  /**
   * 分页查询配置选项列表。
   *
   * @param name 选项名称（支持模糊匹配），可为 null
   * @param pageable 分页参数
   * @return 包含选项列表的分页对象
   */
  public Pagination<Option> queryOptions(@Nullable String name, Pageable pageable) {
    return queryOptions(name, null, pageable);
  }

  /**
   * 按命名空间和名称分页查询配置。空分组表示全部配置，点号表示无命名空间的配置。
   */
  public Pagination<Option> queryOptions(@Nullable String name, @Nullable String group, Pageable pageable) {
    List<String> names = null;
    if (group != null && !group.isEmpty()) {
      // 按完整配置名匹配，避免前缀中的通配字符影响分组结果。
      names = listOptions().stream().map(Option::getName)
              .filter(key -> group.equals(optionGroup(key))).toList();
      if (names.isEmpty()) {
        return new Pagination<>(0, 0, pageable.pageSize(), pageable.pageNumber(), List.of());
      }
    }
    return Pagination.from(entityManager.page(Option.class, new OptionName(name, names), pageable));
  }

  public List<OptionGroup> optionGroups() {
    var counts = new TreeMap<String, Integer>();
    for (Option option : listOptions()) {
      counts.merge(optionGroup(option.getName()), 1, Integer::sum);
    }
    return counts.entrySet().stream().map(entry ->
            new OptionGroup(entry.getKey(), entry.getValue())).toList();
  }

  private static String optionGroup(String name) {
    int separator = name.indexOf('.');
    // 点号表示没有命名空间的历史配置。
    return separator > 0 ? name.substring(0, separator) : ".";
  }

  public record OptionGroup(String group, int count) {
  }

  /**
   * 用于构建选项名称查询条件的内部类。
   * 该类通过 {@link EntityRef} 注解关联到 {@link Option} 实体，
   * 并使用 {@link Like} 注解实现名称字段的模糊匹配，使用 {@link In} 限定分组内的配置项。
   */
  @EntityRef(Option.class)
  @OrderByClause("name ASC")
  static class OptionName {

    /**
     * 选项名称（支持模糊匹配）。
     */
    @Like
    public final @Nullable String name;

    @In("name")
    public final @Nullable List<String> names;

    public OptionName(@Nullable String name, @Nullable List<String> names) {
      this.name = name;
      this.names = names;
    }

  }

  // ------------------------------------------------------------------------
  // Implementation EnumerablePropertySource
  // ------------------------------------------------------------------------

  private final static class OptionsPropertySource extends EnumerablePropertySource<OptionService> {

    private volatile Map<String, String> optionsMap = Collections.emptyMap();

    private volatile Map<String, String> publicOptionsMap = Collections.emptyMap();

    public OptionsPropertySource(String name, OptionService source) {
      super(name, source);
    }

    public synchronized void updateCache() {
      var optionsMap = new HashMap<String, String>();
      var publicOptionsMap = new HashMap<String, String>();
      List<Option> options = source.listOptions();
      for (Option option : options) {
        optionsMap.put(option.getName(), option.getValue());
        if (Boolean.TRUE.equals(option.getOpen())) {
          publicOptionsMap.put(option.getName(), option.getValue());
        }
      }

      this.optionsMap = Collections.unmodifiableMap(optionsMap);
      this.publicOptionsMap = Collections.unmodifiableMap(publicOptionsMap);

      List<Object> configBindingBeans = source.beanFactory.getAnnotatedBeans(ConfigBinding.class);
      for (Object configBindingBean : configBindingBeans) {
        resolveBinding(configBindingBean);
      }
    }

    @Override
    public synchronized @Nullable String getProperty(String name) {
      return optionsMap.get(name);
    }

    @Override
    public synchronized boolean containsProperty(String name) {
      return optionsMap.containsKey(name);
    }

    @Override
    public synchronized String[] getPropertyNames() {
      return StringUtils.toStringArray(optionsMap.keySet());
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
      ConfigBinding annotation = beanClass.getAnnotation(ConfigBinding.class);
      if (annotation != null) {
        return annotation.value();
      }
      return BlogConstant.BLANK;
    }

    private static String getKey(String prefix, BeanProperty field) {
      ConfigBinding bindingOnField = field.getAnnotation(ConfigBinding.class);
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
