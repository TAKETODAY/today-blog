import React, { useCallback, useEffect, useRef, useState } from 'react';
import { PageContainer } from '@ant-design/pro-layout';
import { Alert, Button, Card, Col, Input, Menu, Row, Space, Spin, Switch, Tag, Tooltip, Typography } from 'antd';
import { CheckOutlined, CloseOutlined, EditOutlined } from '@ant-design/icons';
import { Link } from '@umijs/max';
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
  const [group, setGroup] = useState(ALL);
  const [name, setName] = useState('');
  const [groupsLoading, setGroupsLoading] = useState(true);
  const [groupsFailed, setGroupsFailed] = useState(false);
  const t = useSiteTranslation();

  const loadGroups = useCallback(async () => {
    setGroupsLoading(true);
    setGroupsFailed(false);
    try {
      const result: OptionGroup[] = await queryGroups();
      setGroups([...result].sort((a, b) => groupRank(a.group) - groupRank(b.group) || a.group.localeCompare(b.group)));
      setGroup(current => current === ALL || result.some(item => item.group === current) ? current : ALL);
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

  const menuItems = [{ group: ALL, count: groups.reduce((total, item) => total + item.count, 0) }, ...groups]
    .map(item => ({
      key: `group:${item.group}`,
      label: <div style={{ display: 'flex', justifyContent: 'space-between', gap: 8 }}>
        <Typography.Text ellipsis={{ tooltip: groupTitle(item.group) }} style={{ minWidth: 0, color: 'inherit' }}>
          {groupTitle(item.group)}
        </Typography.Text>
        {!groupsLoading && !groupsFailed && <Typography.Text type="secondary">{item.count}</Typography.Text>}
      </div>,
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
      <PageContainer header={{ title: t('options.systemSettings') }}>
        <Row gutter={[16, 16]} align="top">
          <Col xs={24} md={7} lg={6} xl={5}>
            <Card title={t('options.categories')} bodyStyle={{ padding: '8px 0' }}>
              {groupsFailed && <Alert type="error" showIcon message={t('options.groupsLoadFailed')}
                                      action={<Button size="small" onClick={loadGroups}>{t('options.retry')}</Button>}/>}
              <Spin spinning={groupsLoading}>
                <Menu mode="inline" style={{ borderRight: 0 }} items={menuItems}
                      selectedKeys={[`group:${group}`]}
                      onClick={({ key }) => setGroup(key.slice('group:'.length))}/>
              </Spin>
            </Card>
          </Col>
          <Col xs={24} md={17} lg={18} xl={19} style={{ minWidth: 0 }}>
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
          </Col>
        </Row>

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
