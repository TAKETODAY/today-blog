import React, { useCallback, useEffect, useRef, useState } from 'react';
import { PageContainer } from '@ant-design/pro-layout';
import { Alert, Button, Grid, Input, message, Space, Spin, Switch, Tag, Tooltip, Typography } from 'antd';
import { CheckOutlined, CloseOutlined, EditOutlined } from '@ant-design/icons';
import { history, Link, useLocation } from '@umijs/max';
import { queryGroups, querySettings, updateSecretSetting, updateSetting } from './service';
import SettingEditForm, { SETTING_EDIT_FORM_ID, SettingChange } from './SettingEditForm';
import ProTable, { ActionType, ProColumns } from '@ant-design/pro-table'
import { SettingGroup, SettingItem } from './types';
import { applySiteSettings } from '@/utils/site-display';
import { useSiteTranslation } from '@/utils/use-site-translation';
import { showHttpErrorMessage } from '@/utils/error-handler';
import { SITE_LOCALE, SITE_TIME_ZONE } from '../../../../../common/site-settings';
import ColumnResizeHandle from './ColumnResizeHandle';
import { SMTP_PREFIX } from './mailSettings';

type SettingsColumn = ProColumns<SettingItem> & { key: string; width: number; title: string };

const groupOrder = ['site', 'article', 'comment', 'auth', 'mail', 'upload', 'frontend', 'maintenance'];
const DEFAULT_GROUP = 'site';
const UNGROUPED = '.';
const PASSKEY = 'auth.passkey';
const UPGRADE_PREFIX = 'maintenance.upgrade.';
const FRONTEND_CACHE_PRESETS = 'frontend.cache.presets';

const groupRank = (group: string) => {
  if (group === UNGROUPED) {
    return groupOrder.length + 1;
  }
  const index = groupOrder.indexOf(group);
  return index < 0 ? groupOrder.length : index;
};

const ConfigManagement: React.FC = () => {
  const actionRef = useRef<ActionType>()
  const [editingName, setEditingName] = useState<string | null>(null);
  const [savingName, setSavingName] = useState<string | null>(null);
  const savingRef = useRef(false);
  const [groups, setGroups] = useState<SettingGroup[]>([]);
  const { pathname, search, hash } = useLocation();
  const requestedGroup = new URLSearchParams(search).get('group');
  const defaultGroup = groups[0]?.group ?? DEFAULT_GROUP;
  const [searchInput, setSearchInput] = useState('');
  const [name, setName] = useState('');
  const [groupsLoading, setGroupsLoading] = useState(true);
  const [groupsFailed, setGroupsFailed] = useState(false);
  const [columnWidths, setColumnWidths] = useState<Partial<Record<string, number>>>({});
  const { md } = Grid.useBreakpoint();
  const t = useSiteTranslation();
  const invalidGroup = !groupsLoading && !groupsFailed && !!requestedGroup
    && !groups.some(item => item.group === requestedGroup);
  const group = (!invalidGroup && requestedGroup) || defaultGroup;

  useEffect(() => {
    setEditingName(null);
  }, [group, name]);

  const selectGroup = useCallback((nextGroup: string, replace = false) => {
    const params = new URLSearchParams(search);
    if (nextGroup === defaultGroup) {
      params.delete('group');
    } else {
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
    } else {
      history.push(location);
    }
  }, [defaultGroup, pathname, search, hash]);

  const loadGroups = useCallback(async () => {
    setGroupsLoading(true);
    setGroupsFailed(false);
    try {
      const result: SettingGroup[] = await queryGroups();
      setGroups([...result].sort((a, b) => groupRank(a.group) - groupRank(b.group) || a.group.localeCompare(b.group)));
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
    return groups.find(item => item.group === key)?.name || key;
  };

  const groupDescription = groups.find(item => item.group === group)?.description?.trim() ||
    (group === UNGROUPED || groupOrder.includes(group)
      ? t(`settings.groupDescription.${group === UNGROUPED ? 'other' : group}`)
      : `${group}.*`);

  const tabList = groups.map(item => ({
    key: item.group,
    tab: <Space size={6}>
      {groupTitle(item.group)}
      <Typography.Text type="secondary">{item.count}</Typography.Text>
    </Space>,
  }));

  const reload = useCallback(async () => {
    await actionRef.current?.reload()
  }, [])

  const handleSave = async (record: SettingItem, change: SettingChange) => {
    if (savingRef.current) {
      return;
    }
    savingRef.current = true;
    setSavingName(record.name);
    try {
      if ('secretAction' in change) {
        const saved = await updateSecretSetting({
          name: record.name, action: change.secretAction, value: change.value,
        }, change.password);
        if (!saved) {
          message.error(t('settings.secret.passkeyUnavailable'));
          return;
        }
      } else {
        await updateSetting({ name: record.name, value: change.value });
        if (record.name === SITE_LOCALE || record.name === SITE_TIME_ZONE) {
          applySiteSettings({ [record.name]: change.value });
        }
      }
      message.success(t('settings.saved'));
      setEditingName(null);
      await reload();
    }
    catch (error) {
      const fallback = record.secret ? 'settings.secret.saveFailed'
        : record.name.startsWith(SMTP_PREFIX) ? 'settings.smtp.saveFailed' : 'settings.saveFailed';
      showHttpErrorMessage(error, t(fallback));
    }
    finally {
      savingRef.current = false;
      setSavingName(null);
    }
  };

  const columns: SettingsColumn[] = [
    {
      fixed: md ? 'left' : undefined,
      title: t('settings.name'),
      key: 'name',
      width: 180,
      ellipsis: true,
      render: (_, record) => {
        const separator = record.name.indexOf('.');
        const recordGroup = separator > 0 ? record.name.slice(0, separator) : UNGROUPED;
        const displayName = record.label || record.name;
        return <>
          <div style={{ display: 'flex', alignItems: 'baseline', gap: 8 }}>
            <Tooltip title={displayName}>
              <Typography.Text strong={!!record.label} ellipsis
                               style={record.label ? { minWidth: 0 } : { minWidth: 0, fontFamily: 'monospace', fontSize: 13 }}>
                {displayName}
              </Typography.Text>
            </Tooltip>
            <Typography.Text style={{ flexShrink: 0, fontSize: 12, color: record.open ? '#237804' : '#531dab' }}>
              {t(record.open ? 'settings.public' : 'settings.internal')}
            </Typography.Text>
          </div>
          {record.label &&
            <Typography.Text type="secondary" ellipsis
                             style={{ display: 'block', fontFamily: 'monospace', fontSize: 13 }}>
              {record.name}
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
        if (editingName === record.name) {
          return <SettingEditForm key={record.name} setting={record} saving={savingName === record.name}
                                  onSave={change => handleSave(record, change)} onCancel={() => setEditingName(null)}/>;
        }
        if (record.secret) {
          return <Typography.Text type="secondary">{t(record.configured ? 'settings.secret.configured' : 'settings.secret.unset')}</Typography.Text>;
        }
        if (record.name === PASSKEY) {
          return <Typography.Text type="secondary">{t('settings.managedInAccount')}</Typography.Text>;
        }
        if (record.valueType === 'bool') {
          return <Switch checked={record.value === 'true'} loading={savingName === record.name}
                         disabled={!!editingName || !!savingName || record.name.startsWith(UPGRADE_PREFIX) || record.name === FRONTEND_CACHE_PRESETS}
                         aria-label={record.label || record.name}
                         checkedChildren={<CheckOutlined/>} unCheckedChildren={<CloseOutlined/>}
                         onChange={checked => handleSave(record, { value: String(checked) })}/>;
        }
        return <span>{record.value || <Tag>N/A</Tag>}</span>;
      },
    },
    {
      title: t('settings.actions'),
      key: 'action',
      width: 130,
      align: 'center',
      hideInSearch: true,
      render: (_, record) => {
        if (record.name === PASSKEY) {
          return <Link to="/system/account">{t('settings.accountSettings')}</Link>;
        }
        if (record.name.startsWith(UPGRADE_PREFIX)) {
          return <Link to="/system/upgrade">{t('settings.upgradeSettings')}</Link>;
        }
        if (record.name === FRONTEND_CACHE_PRESETS) {
          return <Link to="/system/frontend-cache">{t('settings.frontendCache')}</Link>;
        }
        if (editingName === record.name) {
          return <Space size={4} wrap>
            <Button type="link" size="small" htmlType="submit" form={SETTING_EDIT_FORM_ID}
                    loading={savingName === record.name}>{t('settings.save')}</Button>
            <Button type="link" size="small" disabled={!!savingName}
                    onClick={() => setEditingName(null)}>{t('settings.cancel')}</Button>
          </Space>;
        }
        if (!record.secret && record.valueType === 'bool') {
          return null;
        }
        return <Button type="link" size="small" icon={<EditOutlined/>} disabled={!!editingName || !!savingName}
                       onClick={() => setEditingName(record.name)}>{t('settings.edit')}</Button>;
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
      {groupsFailed && <Alert type="error" showIcon message={t('settings.groupsLoadFailed')}
                              style={{ marginBottom: 16 }}
                              action={<Button size="small" onClick={loadGroups}>{t('settings.retry')}</Button>}/>}
      <ProTable<SettingItem>
        key={JSON.stringify(name ? ['search', name] : ['group', group])}
        rowKey="name"
        headerTitle={<div>
          <Typography.Title level={5} style={{ marginBottom: 4 }}>
            {name ? t('settings.searchResults') : groupTitle(group)}
          </Typography.Title>
          <Typography.Text type="secondary" style={{ fontSize: 13 }}>
            {name || groupDescription}
          </Typography.Text>
        </div>}
        actionRef={actionRef}
        request={querySettings}
        params={name ? { name } : { group }}
        pagination={false}
        search={false}
        columns={resizableColumns}
        tableLayout="fixed"
        scroll={{ x: resizableColumns.reduce((total, column) => total + column.width, 0) }}
      />

    </PageContainer>
  );
};

export default ConfigManagement;
