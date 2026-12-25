import React, { useCallback, useEffect, useRef, useState } from 'react';
import { PageContainer } from '@ant-design/pro-layout';
import { Alert, Button, Descriptions, Form, Grid, Input, message, Modal, Space, Spin, Switch, Tag, Tooltip, Typography } from 'antd';
import { CheckOutlined, CloseOutlined, EditOutlined, EyeOutlined } from '@ant-design/icons';
import { history, Link, useLocation } from '@umijs/max';
import { queryGroups, querySettings, restoreDefaultSetting, updateSettings, updateSettingsWithSecrets } from './service';
import type { SettingDraft } from './SettingEditForm';
import SettingEditForm, { serializeSettingValue, validateSettingValue } from './SettingEditForm';
import ConfirmSecretSetting from './ConfirmSecretSetting';
import RevealSettingValue from './RevealSettingValue';
import ProTable, { ActionType, ProColumns } from '@ant-design/pro-table'
import { SettingGroup, SettingItem } from './types';
import { applySiteSettings } from '@/utils/site-display';
import { useSiteTranslation } from '@/utils/use-site-translation';
import { showHttpErrorMessage } from '@/utils/error-handler';
import { SITE_LOCALE, SITE_TIME_ZONE } from '../../../../../common/site-settings';
import { describeHttpError } from '../../../../../common/http-error';
import ColumnResizeHandle from './ColumnResizeHandle';

type SettingsColumn = ProColumns<SettingItem> & { key: string; width: number; title: string };
type SettingsBatch = {
  changes: Record<string, string | null>;
  secrets: Record<string, { action: 'replace' | 'clear'; value?: string }>;
};

const groupOrder = ['site', 'article', 'comment', 'auth', 'mail', 'upload', 'frontend', 'maintenance'];
const DEFAULT_GROUP = 'site';
const UNGROUPED = '.';
const PASSKEY = 'auth.passkey';
const UPGRADE_PREFIX = 'maintenance.upgrade.';
const FRONTEND_CACHE_PRESETS = 'frontend.cache.presets';

const isPasskeySetting = (id: string) => id === PASSKEY || id.startsWith(`${PASSKEY}.`);

const compareValues = (current: string, next: string, showSharedText: boolean) => {
  if (!showSharedText) {
    return { prefix: '', removed: current, added: next, suffix: '' };
  }

  const before = Array.from(current);
  const after = Array.from(next);
  const sharedLength = Math.min(before.length, after.length);
  let start = 0;
  while (start < sharedLength && before[start] === after[start]) {
    start++;
  }

  let end = 0;
  while (end < sharedLength - start && before[before.length - 1 - end] === after[after.length - 1 - end]) {
    end++;
  }

  return {
    prefix: before.slice(0, start).join(''),
    removed: before.slice(start, before.length - end).join(''),
    added: after.slice(start, after.length - end).join(''),
    suffix: before.slice(before.length - end).join(''),
  };
};

const groupRank = (group: string) => {
  if (group === UNGROUPED) {
    return groupOrder.length + 1;
  }
  const index = groupOrder.indexOf(group);
  return index < 0 ? groupOrder.length : index;
};

const ConfigManagement: React.FC = () => {
  const actionRef = useRef<ActionType>()
  const [drafts, setDrafts] = useState(new Map<string, SettingDraft>());
  const [draftErrors, setDraftErrors] = useState(new Map<string, string>());
  const [pendingBatch, setPendingBatch] = useState<SettingsBatch | null>(null);
  const [restorePreview, setRestorePreview] = useState<SettingItem | null>(null);
  const [revealSetting, setRevealSetting] = useState<SettingItem | null>(null);
  const [saving, setSaving] = useState(false);
  const savingRef = useRef(false);
  const [groups, setGroups] = useState<SettingGroup[]>([]);
  const { pathname, search, hash } = useLocation();
  const requestedGroup = new URLSearchParams(search).get('group');
  const defaultGroup = groups[0]?.id ?? DEFAULT_GROUP;
  const [searchInput, setSearchInput] = useState('');
  const [name, setName] = useState('');
  const [groupsLoading, setGroupsLoading] = useState(true);
  const [groupsFailed, setGroupsFailed] = useState(false);
  const [columnWidths, setColumnWidths] = useState<Partial<Record<string, number>>>({});
  const { md } = Grid.useBreakpoint();
  const t = useSiteTranslation();
  const invalidGroup = !groupsLoading && !groupsFailed && !!requestedGroup
    && !groups.some(item => item.id === requestedGroup);
  const group = (!invalidGroup && requestedGroup) || defaultGroup;

  const actionsDisabled = saving || !!restorePreview || !!pendingBatch || !!revealSetting;

  useEffect(() => {
    setRevealSetting(null);
  }, [pathname, search, hash, name]);

  const selectGroup = useCallback((nextGroup: string, replace = false) => {
    const params = new URLSearchParams(search);
    if (nextGroup === defaultGroup) {
      params.delete('group');
    }
    else {
      params.set('group', nextGroup);
    }
    const queryString = params.toString();
    const nextSearch = queryString ? `?${queryString}` : '';
    if (nextSearch === search) {
      return;
    }
    const location = { pathname, search: nextSearch, hash };
    if (replace) {
      history.replace(location);
    }
    else {
      history.push(location);
    }
  }, [defaultGroup, pathname, search, hash]);

  const loadGroups = useCallback(async () => {
    setGroupsLoading(true);
    setGroupsFailed(false);
    try {
      const result: SettingGroup[] = await queryGroups();
      setGroups([...result].sort((a, b) => groupRank(a.id) - groupRank(b.id) || a.id.localeCompare(b.id)));
    }
    catch {
      setGroupsFailed(true);
    }
    finally {
      setGroupsLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadGroups();
  }, [loadGroups]);

  useEffect(() => {
    if (invalidGroup) {
      selectGroup(defaultGroup, true);
    }
  }, [defaultGroup, invalidGroup, selectGroup]);

  const submitSearch = (value: string) => {
    const trimmed = value.trim();
    setSearchInput(trimmed);
    setName(trimmed);
  };

  const groupTitle = (key: string) => {
    if (key === UNGROUPED) {
      return t('settings.group.other');
    }
    if (groupOrder.includes(key)) {
      return t(`settings.group.${key}`);
    }
    return groups.find(item => item.id === key)?.name || key;
  };

  const groupDescription = groups.find(item => item.id === group)?.description?.trim() ||
    (group === UNGROUPED || groupOrder.includes(group)
      ? t(`settings.groupDescription.${group === UNGROUPED ? 'other' : group}`)
      : `${group}.*`);

  const tabList = groups.map(item => ({
    key: item.id,
    tab: (
      <Space size={6}>
        {groupTitle(item.id)}
        <Typography.Text type="secondary">{item.count}</Typography.Text>
      </Space>
    ),
  }));

  const reload = useCallback(async () => {
    await actionRef.current?.reload()
  }, [])

  const updateDraft = (settingId: string, draft?: SettingDraft) => {
    if (savingRef.current) {
      return;
    }
    setDrafts(current => {
      const next = new Map(current);
      if (draft) {
        next.set(settingId, draft);
      }
      else {
        next.delete(settingId);
      }
      return next;
    });
    setDraftErrors(current => {
      if (!current.has(settingId)) {
        return current;
      }
      const next = new Map(current);
      next.delete(settingId);
      return next;
    });
  };

  const changedDrafts = Array.from(drafts.values()).filter(draft => {
    const { setting, value, secretAction } = draft;
    return setting.secret
      ? secretAction === 'replace' || secretAction === 'clear'
      : serializeSettingValue(setting, value) !== serializeSettingValue(setting, setting.value);
  });

  const saveBatch = async (batch: SettingsBatch, password?: string) => {
    if (savingRef.current) {
      return;
    }
    savingRef.current = true;
    setSaving(true);
    const hasSecrets = Object.keys(batch.secrets).length > 0;
    try {
      if (hasSecrets) {
        const saved = await updateSettingsWithSecrets(batch, password);
        if (!saved) {
          message.error(t('settings.secret.passkeyUnavailable'));
          return;
        }
      }
      else {
        await updateSettings(batch.changes);
      }
      const siteChanges = Object.entries(batch.changes).filter(([key, value]) =>
        value !== null && (key === SITE_LOCALE || key === SITE_TIME_ZONE));
      if (siteChanges.length) {
        applySiteSettings(Object.fromEntries(siteChanges));
      }
      setDrafts(new Map());
      setDraftErrors(new Map());
      setPendingBatch(null);
      message.success(t('settings.saved'));
      await reload();
    }
    catch (error) {
      const problem = describeHttpError(error, key => key);
      const errors = new Map<string, string>();
      for (const { field, detail } of problem.validation) {
        if (field && (Object.hasOwn(batch.changes, field) || Object.hasOwn(batch.secrets, field))) {
          errors.set(field, detail);
        }
      }
      if (errors.size) {
        setDraftErrors(errors);
        setPendingBatch(null);
      }
      if (hasSecrets && password === undefined && problem.code === 'auth.invalid_credentials') {
        message.error(t('settings.secret.passkeyVerificationFailed'));
      }
      else {
        showHttpErrorMessage(error, t('settings.saveFailed'));
      }
    }
    finally {
      savingRef.current = false;
      setSaving(false);
    }
  };

  const handleSaveAll = () => {
    if (actionsDisabled || savingRef.current || !changedDrafts.length) {
      return;
    }
    const changes = new Map<string, string | null>();
    const secrets = new Map<string, SettingsBatch['secrets'][string]>();
    const errors = new Map<string, string>();
    for (const { setting, value, secretAction } of changedDrafts) {
      if (setting.secret) {
        if (secretAction === 'replace' && !value) {
          errors.set(setting.id, t('settings.enterAValue'));
        }
        else if (secretAction === 'replace' || secretAction === 'clear') {
          secrets.set(setting.id, { action: secretAction, value: secretAction === 'replace' ? value ?? undefined : undefined });
        }
      }
      else {
        const next = serializeSettingValue(setting, value);
        const error = validateSettingValue(setting, next);
        if (error) {
          errors.set(setting.id, t(error));
        }
        else {
          changes.set(setting.id, next);
        }
      }
    }
    setDraftErrors(errors);
    if (errors.size) {
      const first = changedDrafts.find(({ setting }) => errors.has(setting.id))!.setting;
      message.error(t('settings.batchInvalid', { name: first.name || first.id, error: errors.get(first.id) }));
      return;
    }

    const batch = { changes: Object.fromEntries(changes), secrets: Object.fromEntries(secrets) };
    if (secrets.size) {
      setPendingBatch(batch);
    }
    else {
      void saveBatch(batch);
    }
  };

  const handleRestore = async () => {
    if (!restorePreview || savingRef.current) {
      return;
    }
    const { id, value, defaultValue } = restorePreview;
    savingRef.current = true;
    setSaving(true);
    try {
      await restoreDefaultSetting({ id, currentValue: value ?? null, defaultValue: defaultValue ?? null });
      if (defaultValue != null && (id === SITE_LOCALE || id === SITE_TIME_ZONE)) {
        applySiteSettings({ [id]: defaultValue });
      }
      setRestorePreview(null);
      message.success(t('settings.defaultRestored'));
      await reload();
    }
    catch (error) {
      showHttpErrorMessage(error, t('settings.restoreDefaultFailed'));
      if (error?.response?.status === 409) {
        setRestorePreview(null);
        await reload();
      }
    }
    finally {
      savingRef.current = false;
      setSaving(false);
    }
  };

  const formatPreviewValue = (record: SettingItem, value?: string | null) => {
    if (value == null) {
      return t('settings.nullValue');
    }
    if (value === '') {
      return t('settings.emptyValue');
    }
    if (record.valueType === 'bool' && (value === 'true' || value === 'false')) {
      return t(value === 'true' ? 'settings.on' : 'settings.off');
    }
    const label = record.enumOptions?.find(option => option.value === value)?.label;
    return label && label !== value ? `${label} (${value})` : value;
  };

  const preview = restorePreview
    && compareValues(
      formatPreviewValue(restorePreview, restorePreview.value),
      formatPreviewValue(restorePreview, restorePreview.defaultValue),
      Boolean(restorePreview.value && restorePreview.defaultValue)
      && (restorePreview.valueType === 'string' || restorePreview.valueType === 'number')
    );

  const previewStyle: React.CSSProperties = { whiteSpace: 'pre-wrap', overflowWrap: 'anywhere' };
  const columns: SettingsColumn[] = [
    {
      fixed: md ? 'left' : undefined,
      title: t('settings.name'),
      key: 'name',
      width: 130,
      ellipsis: true,
      render: (_, record) => {
        const separator = record.id?.indexOf('.');
        const recordGroup = separator > 0 ? record.id.slice(0, separator) : UNGROUPED;
        const displayName = record.name || record.id;
        return <>
          <div style={{ display: 'flex', alignItems: 'baseline', gap: 8 }}>
            <Tooltip title={displayName}>
              <Typography.Text strong={!!record.name} ellipsis
                style={record.name ? { minWidth: 0 } : { minWidth: 0, fontFamily: 'monospace', fontSize: 13 }}>
                {displayName}
              </Typography.Text>
            </Tooltip>
            <Typography.Text style={{ flexShrink: 0, fontSize: 12, color: record.open ? '#237804' : '#531dab' }}>
              {t(record.open ? 'settings.public' : 'settings.internal')}
            </Typography.Text>
          </div>
          {record.name &&
            <Typography.Text type="secondary" ellipsis style={{ display: 'block', fontFamily: 'monospace', fontSize: 13 }}>
              {record.id}
            </Typography.Text>
          }
          {name &&
            <Typography.Text type="secondary" style={{ fontSize: 12 }}>
              {groupTitle(recordGroup)}
            </Typography.Text>
          }
        </>;
      },
    },
    {
      title: t('settings.description'),
      dataIndex: 'description',
      key: 'description',
      width: 240,
      ellipsis: true,
      hideInSearch: true,
      render: (_, record) => record.description || <Tag>N/A</Tag>,
    },
    {
      title: t('settings.value'),
      key: 'value',
      width: 220,
      ellipsis: true,
      hideInSearch: true,
      render: (_, record) => {
        const draft = drafts.get(record.id);
        const error = draftErrors.get(record.id);
        if (isPasskeySetting(record.id)) {
          return <Typography.Text type="secondary">{t('settings.managedInAccount')}</Typography.Text>;
        }
        if (!record.secret && record.valueType === 'bool') {
          return <Form.Item style={{ marginBottom: 0, whiteSpace: 'normal' }}
            validateStatus={error ? 'error' : undefined} help={error}>
            <Switch checked={(draft?.value ?? record.value) === 'true'}
              disabled={actionsDisabled
                || record.id.startsWith(UPGRADE_PREFIX) || record.id === FRONTEND_CACHE_PRESETS}
              aria-label={record.name || record.id}
              checkedChildren={<CheckOutlined/>} unCheckedChildren={<CloseOutlined/>}
              onChange={checked => updateDraft(record.id, { setting: draft?.setting ?? record, value: String(checked) })}/>
          </Form.Item>;
        }
        if (draft) {
          return <SettingEditForm draft={draft} disabled={actionsDisabled} error={error}
            onChange={next => updateDraft(record.id, next)}/>;
        }
        if (record.secret) {
          return <Space size={8}>
            <Typography.Text type="secondary">{t(record.configured ? 'settings.secret.configured' : 'settings.secret.unset')}</Typography.Text>
            {record.configured && (
              <Button type="link" size="small" icon={<EyeOutlined/>} disabled={actionsDisabled}
                onClick={() => setRevealSetting(record)}>{t('settings.secret.reveal')}</Button>
            )}
          </Space>;
        }

        if (record.value == null || record.value === '') {
          return <Tag>{formatPreviewValue(record, record.value)}</Tag>;
        }
        if (record.valueType === 'enum') {
          const option = record.enumOptions?.find(item => item.value === record.value);
          if (option?.label) {
            const description = option.description?.trim();
            return (
              <span title={description || undefined}>{option.label}
                {description && <Typography.Text type="secondary">{` — ${description}`}</Typography.Text>}
              </span>
            );
          }
          return <Tag>N/A</Tag>;
        }
        return <span>{record.value}</span>;
      },
    },
    {
      title: t('settings.actions'),
      key: 'action',
      width: 190,
      align: 'center',
      hideInSearch: true,
      render: (_, record) => {
        let managedLink: React.ReactNode;
        if (isPasskeySetting(record.id)) {
          managedLink = <Link to="/system/account">{t('settings.accountSettings')}</Link>;
        }
        else if (record.id.startsWith(UPGRADE_PREFIX)) {
          managedLink = <Link to="/system/upgrade">{t('settings.upgradeSettings')}</Link>;
        }
        else if (record.id === FRONTEND_CACHE_PRESETS) {
          managedLink = <Link to="/system/frontend-cache">{t('settings.frontendCache')}</Link>;
        }

        let disabledReason: string | undefined;
        if (managedLink) {
          disabledReason = t('settings.restoreDefaultManaged');
        }
        else if (record.secret || !record.hasDefault) {
          disabledReason = t('settings.noDefaultValue');
        }
        else if ((record.value ?? null) === (record.defaultValue ?? null)) {
          disabledReason = t('settings.alreadyDefault');
        }

        const draft = drafts.get(record.id);
        let editAction = managedLink;
        if (!managedLink && draft) {
          editAction = <Button key="cancel" type="link" size="small" disabled={actionsDisabled}
            onClick={() => updateDraft(record.id)}>{t('settings.cancel')}</Button>;
        }
        else if (!managedLink) {
          editAction = (
            <Button key="edit" type="link" size="small" icon={<EditOutlined/>}
              disabled={actionsDisabled || (!record.secret && record.valueType === 'bool')}
              onClick={() => updateDraft(record.id, {
                setting: record, value: record.secret ? null : record.value ?? null,
              })}>{t('settings.edit')}
            </Button>
          )
        }

        return <Space size={4} wrap>
          {editAction}
          {!managedLink && draft && !record.secret && record.allowNull && (
            <Button type="link" size="small" htmlType="button" disabled={actionsDisabled}
              onClick={() => updateDraft(record.id, { ...draft, value: draft.value === null ? '' : null })}>
              {t(draft.value === null ? 'settings.setEmptyValue' : 'settings.setNullValue')}
            </Button>
          )}
          <Tooltip title={disabledReason}>
            <span>
              <Button type="link" size="small" disabled={actionsDisabled || !!draft || !!disabledReason}
                onClick={() => setRestorePreview(record)}>{t('settings.restoreDefault')}</Button>
            </span>
          </Tooltip>
        </Space>;
      },
    },
  ];

  const resizableColumns = columns.map(column => {
    const width = columnWidths[column.key] ?? column.width;
    return {
      ...column,
      width,
      title: <>
        {column.title}
        <ColumnResizeHandle label={t('settings.resizeColumn', { column: column.title })} width={width}
          onResize={nextWidth => {
            setColumnWidths(widths => {
              if ((widths[column.key] ?? column.width) === nextWidth) {
                return widths;
              }
              return { ...widths, [column.key]: nextWidth };
            });
          }}/>
      </>,
    };
  });

  return (
    <PageContainer header={{
      title: t('settings.systemSettings'),
      extra: <Input.Search allowClear value={searchInput} aria-label={t('settings.search')}
        placeholder={t('settings.search')} onSearch={submitSearch}
        onChange={event => {
          const value = event.target.value;
          setSearchInput(value);
          if (!value) {
            setName('');
          }
        }} style={{ width: 240, maxWidth: '100%' }}/>,
    }}
      tabList={tabList}
      tabActiveKey={name ? '' : group}
      onTabChange={key => {
        submitSearch('');
        selectGroup(key);
      }}
      tabBarExtraContent={groupsLoading ? <Spin size="small"/> : undefined}>
      {groupsFailed &&
        <Alert type="error" showIcon message={t('settings.groupsLoadFailed')}
          style={{ marginBottom: 16 }}
          action={<Button size="small" onClick={loadGroups}>{t('settings.retry')}</Button>}/>
      }
      <ProTable<SettingItem> rowKey="id" actionRef={actionRef} request={querySettings}
        key={JSON.stringify(name ? ['search', name] : ['group', group])}
        headerTitle={<div>
          <Typography.Title level={5} style={{ marginBottom: 4 }}>
            {name ? t('settings.searchResults') : groupTitle(group)}
          </Typography.Title>
          <Typography.Text type="secondary" style={{ fontSize: 13 }}>
            {name || groupDescription}
          </Typography.Text>
        </div>}
        params={name ? { name } : { group }}
        pagination={false}
        search={false}
        toolBarRender={() => [
          changedDrafts.length > 0 && <Typography.Text key="count" type="secondary">
            {t('settings.unsavedCount', { count: changedDrafts.length })}
          </Typography.Text>,
          <Button key="save-all" type="primary" disabled={actionsDisabled || !changedDrafts.length}
            htmlType="button" loading={saving && !restorePreview && !pendingBatch}
            onClick={handleSaveAll}>{t('settings.saveAll')}</Button>,
        ]}
        columns={resizableColumns}
        tableLayout="fixed"
        scroll={{ x: resizableColumns.reduce((total, column) => total + column.width, 0) }}
      />
      <Modal open={!!restorePreview} title={t('settings.restoreDefault')}
        okText={t('settings.confirmRestoreDefault')} cancelText={t('settings.cancel')}
        onOk={handleRestore} onCancel={() => {
        if (!savingRef.current) {
          setRestorePreview(null);
        }
      }}
        confirmLoading={saving} cancelButtonProps={{ disabled: saving }}
        closable={!saving} keyboard={!saving} maskClosable={false}>
        {restorePreview && preview && <Descriptions title={restorePreview.name || restorePreview.id} column={1} size="small" bordered>
          <Descriptions.Item label={t('settings.currentValue')}>
            <span style={previewStyle}>
              {preview.prefix}
              {preview.removed && <del style={{ backgroundColor: '#fff1f0', color: '#a8071a' }}>{preview.removed}</del>}
              {preview.suffix}
            </span>
          </Descriptions.Item>
          <Descriptions.Item label={t('settings.defaultValue')}>
            <span style={previewStyle}>
              {preview.prefix}
              {preview.added && <ins style={{ backgroundColor: '#f6ffed', color: '#237804' }}>{preview.added}</ins>}
              {preview.suffix}
            </span>
          </Descriptions.Item>
        </Descriptions>}
      </Modal>
      {pendingBatch &&
        <ConfirmSecretSetting busy={saving} onConfirm={password => void saveBatch(pendingBatch, password)}
          onConfirmWithPasskey={() => void saveBatch(pendingBatch)}
          onCancel={() => {
            if (!savingRef.current) {
              setPendingBatch(null);
            }
          }}/>}
      {revealSetting && <RevealSettingValue key={revealSetting.id} setting={revealSetting}
        onClose={() => setRevealSetting(null)}/>}

    </PageContainer>
  );
};

export default ConfigManagement;
