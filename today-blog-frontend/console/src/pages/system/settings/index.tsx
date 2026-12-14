import React, { useCallback, useEffect, useRef, useState } from 'react';
import { PageContainer } from '@ant-design/pro-layout';
import { Alert, Button, Input, Space, Spin, Switch, Tag, Tooltip, Typography } from 'antd';
import { CheckOutlined, CloseOutlined, EditOutlined } from '@ant-design/icons';
import { history, Link, useLocation } from '@umijs/max';
import { query, queryGroups } from "./service";
import SettingEditModal from "./SettingEditModal";
import ProTable, { ActionType, ProColumns } from '@ant-design/pro-table'
import { format } from "@/utils";
import { SettingGroup, SettingItem } from './types';
import { applySiteSettings } from '@/utils/site-display';
import { useSiteTranslation } from '@/utils/use-site-translation';
import { SITE_LOCALE, SITE_TIME_ZONE } from '../../../../../common/site-settings';
import { SMTP_PASSWORD } from './mailSettings';

const groupOrder = ['site', 'article', 'comment', 'auth', 'mail', 'upload', 'frontend', 'maintenance'];
const ALL = '';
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

const renderConfigValue = (record: SettingItem): React.ReactNode => {
  if (record.valueType === 'bool') {
    return (
        <Switch disabled checked={record.value === 'true'} checkedChildren={<CheckOutlined/>} unCheckedChildren={<CloseOutlined/>}/>
    );
  }
  return <span>{record.value || <Tag>N/A</Tag>}</span>;
}

const ConfigManagement: React.FC = () => {
  const actionRef = useRef<ActionType>()
  const [editModalVisible, setEditModalVisible] = useState(false);
  const [currentSetting, setCurrentSetting] = useState<SettingItem | null>(null);
  const [groups, setGroups] = useState<SettingGroup[]>([]);
  const { pathname, search, hash } = useLocation();
  const requestedGroup = new URLSearchParams(search).get('group') || ALL;
  const [name, setName] = useState('');
  const [groupsLoading, setGroupsLoading] = useState(true);
  const [groupsFailed, setGroupsFailed] = useState(false);
  const t = useSiteTranslation();
  const invalidGroup = !groupsLoading && !groupsFailed && requestedGroup !== ALL
    && !groups.some(item => item.group === requestedGroup);
  const group = invalidGroup ? ALL : requestedGroup;

  const selectGroup = useCallback((nextGroup: string, replace = false) => {
    const params = new URLSearchParams(search);
    if (nextGroup === ALL) {
      params.delete('group');
    }
    else {
      params.set('group', nextGroup);
    }
    const nextSearch = params.toString();
    const location = { pathname, search: nextSearch ? `?${nextSearch}` : '', hash };
    if (replace) {
      history.replace(location);
    }
    else {
      history.push(location);
    }
  }, [pathname, search, hash]);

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
      selectGroup(ALL, true);
    }
  }, [invalidGroup, selectGroup]);

  const groupTitle = (key: string) => {
    if (key === ALL) {
      return t('settings.group.all');
    }
    if (key === UNGROUPED) {
      return t('settings.group.other');
    }
    if (groupOrder.includes(key)) {
      return t(`settings.group.${key}`);
    }
    return groups.find(item => item.group === key)?.name || key;
  };

  const groupDescription = group === ALL || group === UNGROUPED || groupOrder.includes(group)
    ? t(`settings.groupDescription.${group === ALL ? 'all' : group === UNGROUPED ? 'other' : group}`)
    : groups.find(item => item.group === group)?.description || `${group}.*`;

  const tabList = [{ group: ALL, count: groups.reduce((total, item) => total + item.count, 0) }, ...groups]
    .map(item => ({
      key: `group:${item.group}`,
      tab: <Space size={6}>
        {groupTitle(item.group)}
        {!groupsLoading && !groupsFailed && <Typography.Text type="secondary">{item.count}</Typography.Text>}
      </Space>,
    }));

  const reload = useCallback(async () => {
    await actionRef.current?.reload()
  }, [])

  const handleEdit = (record: SettingItem) => {
    setCurrentSetting(record);
    setEditModalVisible(true);
  }

  const columns: ProColumns<SettingItem>[] = [
    {
      fixed: 'left',
      title: t('settings.name'),
      key: 'name',
      width: 220,
      ellipsis: true,
      render: (_, record) => (
          <Tooltip title={record.name} key={record.name}>
            <span style={{ fontFamily: 'monospace', fontSize: 13 }}>{record.name}</span>
          </Tooltip>
      ),
    },
    {
      title: t('settings.value'),
      key: 'value',
      width: 220,
      ellipsis: true,
      hideInSearch: true,
      render: (_, record) => {
        if (record.name === SMTP_PASSWORD) {
          return <Typography.Text type="secondary">{t('settings.smtp.passwordHidden')}</Typography.Text>;
        }
        return record.name === PASSKEY ? <Typography.Text type="secondary">{t('settings.managedInAccount')}</Typography.Text> : renderConfigValue(record)
      },
    },
    {
      title: t('settings.description'),
      dataIndex: 'description',
      key: 'description',
      width: 240,
      ellipsis: true,
      hideInSearch: true,
      render: (_, record) => {
        const description = record.name === SITE_LOCALE ? t('settings.defaultSiteLanguageZhCN')
          : record.name === SITE_TIME_ZONE ? t('settings.defaultDisplayTimeZoneIANA')
          : record.description;
        return description || <Tag>N/A</Tag>;
      },
    },
    {
      title: t('settings.visibility'),
      width: 100,
      align: 'center',
      hideInSearch: true,
      render: (_, record) => (record.open ? <Tag color="success">{t('settings.public')}</Tag> : <Tag>{t('settings.internal')}</Tag>)
    },
    {
      title: t('settings.updated'),
      width: 180,
      hideInSearch: true,
      render: (_, record: SettingItem) => (record.updateAt ? format(record.updateAt)
          : <Tag>N/A</Tag>)
    },
    {
      title: t('settings.actions'),
      key: 'action',
      width: 130,
      align: 'center',
      hideInSearch: true,
      render: (_, record) => (
          <Space size="small">
            {record.name === PASSKEY ? <Link to="/system/account">{t('settings.accountSettings')}</Link>
              : record.name.startsWith(UPGRADE_PREFIX) ? <Link to="/system/upgrade">{t('settings.upgradeSettings')}</Link>
                : record.name === FRONTEND_CACHE_PRESETS ? <Link to="/system/frontend-cache">{t('settings.frontendCache')}</Link>
                : <a onClick={() => handleEdit(record)}><EditOutlined/>{t('settings.edit')}</a>
            }
          </Space>
      ),
    },
  ];

  return (
      <PageContainer header={{ title: t('settings.systemSettings') }}
                     tabList={tabList}
                     tabActiveKey={`group:${group}`}
                     onTabChange={key => selectGroup(key.slice('group:'.length))}
                     tabBarExtraContent={groupsLoading ? <Spin size="small"/> : undefined}>
        {groupsFailed && <Alert type="error" showIcon message={t('settings.groupsLoadFailed')}
                                style={{ marginBottom: 16 }}
                                action={<Button size="small" onClick={loadGroups}>{t('settings.retry')}</Button>}/>}
        <ProTable<SettingItem>
            key={JSON.stringify([group, name])}
            rowKey="name"
            headerTitle={<div>
              <Typography.Title level={5} style={{ marginBottom: 4 }}>{groupTitle(group)}</Typography.Title>
              <Typography.Text type="secondary" style={{ fontSize: 13 }}>{groupDescription}</Typography.Text>
            </div>}
            actionRef={actionRef}
            request={query}
            params={{ group: group || undefined, name: name || undefined }}
            search={false}
            toolBarRender={() => [<Input.Search key="search" allowClear defaultValue={name}
                placeholder={t('settings.search')} onSearch={value => setName(value.trim())}
                onChange={event => {
                  if (!event.target.value) {
                    setName('');
                  }
                }} style={{ width: 220, maxWidth: '100%' }}/>]}
            columns={columns}
            scroll={{ x: 1090 }}
        />

        <SettingEditModal setting={currentSetting} visible={editModalVisible} onSuccess={({ name, value }) => {
          if (name === SITE_LOCALE || name === SITE_TIME_ZONE) {
            applySiteSettings({ [name]: value });
          }
          setEditModalVisible(false);
          void reload();
        }} onCancel={() => setEditModalVisible(false)}/>

      </PageContainer>
  );
};

export default ConfigManagement;
