import React, { useCallback, useEffect, useRef, useState } from 'react';
import { PageContainer } from '@ant-design/pro-layout';
import { Alert, Button, Input, Space, Spin, Switch, Tag, Tooltip, Typography } from 'antd';
import { CheckOutlined, CloseOutlined, EditOutlined } from '@ant-design/icons';
import { history, Link, useLocation } from '@umijs/max';
import { query, queryGroups } from "./service";
import OptionEditModal from "./OptionEditModal";
import ProTable, { ActionType, ProColumns } from '@ant-design/pro-table'
import { format } from "@/utils";
import { OptionGroup, OptionItem } from './types';
import { applySiteOptions } from '@/utils/site-display';
import { useSiteTranslation } from '@/utils/use-site-translation';
import { SITE_LOCALE, SITE_TIME_ZONE } from '../../../../../common/site-settings';

const groupOrder = ['site', 'article', 'comment', 'auth', 'mail', 'upload', 'frontend'];
const ALL = '';
const UNGROUPED = '.';
const PASSKEY = 'auth.passkey';

const groupRank = (group: string) => {
  if (group === UNGROUPED) {
    return groupOrder.length + 1;
  }
  const index = groupOrder.indexOf(group);
  return index < 0 ? groupOrder.length : index;
};

const renderConfigValue = (record: OptionItem): React.ReactNode => {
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
  const [currentOption, setCurrentOption] = useState<OptionItem | null>(null);
  const [groups, setGroups] = useState<OptionGroup[]>([]);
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
      const result: OptionGroup[] = await queryGroups();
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
      return t('options.group.all');
    }
    if (key === UNGROUPED) {
      return t('options.group.other');
    }
    return groupOrder.includes(key) ? t(`options.group.${key}`) : key;
  };

  const groupDescription = group === ALL || group === UNGROUPED || groupOrder.includes(group)
    ? t(`options.groupDescription.${group === ALL ? 'all' : group === UNGROUPED ? 'other' : group}`)
    : `${group}.*`;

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

  const handleEdit = (record: OptionItem) => {
    setCurrentOption(record);
    setEditModalVisible(true);
  }

  const columns: ProColumns<OptionItem>[] = [
    {
      fixed: 'left',
      title: t('options.name'),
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
      title: t('options.value'),
      key: 'value',
      width: 220,
      ellipsis: true,
      hideInSearch: true,
      render: (_, record) => {
        return record.name === PASSKEY ? <Typography.Text type="secondary">{t('options.managedInAccount')}</Typography.Text> : renderConfigValue(record)
      },
    },
    {
      title: t('options.description'),
      dataIndex: 'description',
      key: 'description',
      width: 240,
      ellipsis: true,
      hideInSearch: true,
      render: (_, record) => {
        const description = record.name === SITE_LOCALE ? t('options.defaultSiteLanguageZhCN')
          : record.name === SITE_TIME_ZONE ? t('options.defaultDisplayTimeZoneIANA')
          : record.description;
        return description || <Tag>N/A</Tag>;
      },
    },
    {
      title: t('options.visibility'),
      width: 100,
      align: 'center',
      hideInSearch: true,
      render: (_, record) => (record.open ? <Tag color="success">{t('options.public')}</Tag> : <Tag>{t('options.internal')}</Tag>)
    },
    {
      title: t('options.updated'),
      width: 180,
      hideInSearch: true,
      render: (_, record: OptionItem) => (record.updateAt ? format(record.updateAt)
          : <Tag>N/A</Tag>)
    },
    {
      title: t('options.actions'),
      key: 'action',
      width: 130,
      align: 'center',
      hideInSearch: true,
      render: (_, record) => (
          <Space size="small">
            {record.name === PASSKEY ? <Link to="/system/account">{t('options.accountSettings')}</Link> :
            <a onClick={() => handleEdit(record)}><EditOutlined/>{t('options.edit')}</a>
            }
          </Space>
      ),
    },
  ];

  return (
      <PageContainer header={{ title: t('options.systemSettings') }}
                     tabList={tabList}
                     tabActiveKey={`group:${group}`}
                     onTabChange={key => selectGroup(key.slice('group:'.length))}
                     tabBarExtraContent={groupsLoading ? <Spin size="small"/> : undefined}>
        {groupsFailed && <Alert type="error" showIcon message={t('options.groupsLoadFailed')}
                                style={{ marginBottom: 16 }}
                                action={<Button size="small" onClick={loadGroups}>{t('options.retry')}</Button>}/>}
        <ProTable<OptionItem>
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
                placeholder={t('options.search')} onSearch={value => setName(value.trim())}
                onChange={event => {
                  if (!event.target.value) {
                    setName('');
                  }
                }} style={{ width: 220, maxWidth: '100%' }}/>]}
            columns={columns}
            scroll={{ x: 1090 }}
        />

        <OptionEditModal option={currentOption} visible={editModalVisible} onSuccess={({ name, value }) => {
          if (name === SITE_LOCALE || name === SITE_TIME_ZONE) {
            applySiteOptions({ [name]: value });
          }
          setEditModalVisible(false);
          void reload();
        }} onCancel={() => setEditModalVisible(false)}/>

      </PageContainer>
  );
};

export default ConfigManagement;
