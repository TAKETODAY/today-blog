import React, { useCallback, useEffect, useState } from 'react';
import { PageContainer } from '@ant-design/pro-layout';
import { Alert, Button, Card, message, Modal, Space, Tabs } from 'antd';
import { UploadOutlined } from '@ant-design/icons';
import { http } from '@/utils/http';
import { showHttpErrorMessage } from '@/utils/error-handler';
import type { Environment, Options, UpgradePackage, UpgradeRecord, VersionInfo } from './types';
import { parseOptions, taskKey, terminal } from './utils';
import { useMaintenance } from './useMaintenance';
import { useUpgradeSettings } from './useUpgradeSettings';
import { useSiteTranslation } from '@/utils/use-site-translation';
import { siteText } from '@/utils/site-i18n';
import UpgradeHeaderExtra from './UpgradeHeaderExtra';
import UpgradePackageTable from './UpgradePackageTable';
import UpgradeTaskProgress from './UpgradeTaskProgress';
import UpgradeHistoryTable from './UpgradeHistoryTable';
import UpgradeConfigModal from './UpgradeConfigModal';
import UploadPackageModal from './UploadPackageModal';
import EditPackageModal from './EditPackageModal';
import StartUpgradeModal from './StartUpgradeModal';
import MaintenanceModal from './MaintenanceModal';
import './index.less';

type Dialog =
    | { type: 'upload' }
    | { type: 'edit'; item: UpgradePackage }
    | { type: 'start'; item: UpgradePackage };

export default function SystemUpgrade() {
  const t = useSiteTranslation();
  const [version, setVersion] = useState<VersionInfo>({ version: '' });
  const [record, setRecord] = useState<UpgradeRecord>();
  const [id, setId] = useState(() => localStorage.getItem(taskKey) || '');
  const [records, setRecords] = useState<UpgradeRecord[]>([]);
  const [packages, setPackages] = useState<UpgradePackage[]>([]);
  const [environment, setEnvironment] = useState<Environment>();
  const [refreshing, setRefreshing] = useState(false);
  const [loaded, setLoaded] = useState(false);
  const [tab, setTab] = useState('run');
  const [disconnected, setDisconnected] = useState(false);
  const [needsLogin, setNeedsLogin] = useState(false);
  const [options, setOptions] = useState<Options>(() => parseOptions());
  const [dialog, setDialog] = useState<Dialog>();
  const [configOpen, setConfigOpen] = useState(false);
  const maintenance = useMaintenance();
  const settings = useUpgradeSettings();
  const { apply: applySettings } = settings;
  const { setStatus: setMaintenanceStatus } = maintenance;

  const selectRecord = useCallback((next: UpgradeRecord) => {
    setRecord(next);
    setTab('run');
    setId(String(next.id));
    localStorage.setItem(taskKey, String(next.id));
  }, []);

  const reloadPackages = useCallback(async () => {
    const response = await http.get('/api/console/maintenance/upgrade/packages');
    const list = response.data as UpgradePackage[];
    setPackages(list);
    return list;
  }, []);

  const refresh = useCallback(async () => {
    setRefreshing(true);
    try {
      const [current, history, env, maintenanceStatus] = await Promise.all([
        http.get('/api/console/maintenance/upgrade/current'),
        http.get('/api/console/maintenance/upgrade/records'),
        http.get('/api/console/maintenance/upgrade/environment'),
        http.get('/api/console/maintenance'),
      ]);
      setVersion(current.data);
      setRecords(history.data);
      setEnvironment(env.data);
      setMaintenanceStatus(maintenanceStatus.data);
      return history.data as UpgradeRecord[];
    }
    finally {
      setRefreshing(false);
    }
  }, [setMaintenanceStatus]);

  useEffect(() => {
    let cancelled = false;

    async function load() {
      try {
        const [settingsResponse, history] = await Promise.all([
          http.get('/api/console/maintenance/upgrade/settings'),
          refresh(),
          reloadPackages(),
        ]);
        if (cancelled) {
          return;
        }
        const defaults = parseOptions(settingsResponse.data);
        setOptions(defaults);
        applySettings(defaults);
        const active = history.find(item => !terminal.includes(item.status));
        if (active) {
          selectRecord(active);
        }
        setLoaded(true);
      }
      catch (error) {
        showHttpErrorMessage(error, siteText('upgrade.couldNotLoadUpgradeStatus'));
      }
    }

    load();
    return () => {
      cancelled = true;
    };
  }, [refresh, reloadPackages, applySettings, selectRecord]);

  useEffect(() => {
    if (!id) {
      return undefined;
    }
    let cancelled = false;
    let timer: ReturnType<typeof setTimeout>;

    async function poll() {
      let done = false;
      try {
        const response = await http.get(`/api/console/maintenance/upgrade/records/${id}`);
        if (cancelled) {
          return;
        }
        setRecord(response.data);
        setDisconnected(false);
        setNeedsLogin(false);
        done = terminal.includes(response.data.status);
        if (done) {
          await refresh();
          await reloadPackages();
        }
      }
      catch (error) {
        if (!cancelled) {
          setDisconnected(true);
          setNeedsLogin(error?.response?.status === 401);
        }
      }
      if (!cancelled && !done) {
        timer = setTimeout(poll, 4000);
      }
    }

    poll();
    return () => {
      cancelled = true;
      clearTimeout(timer);
    };
  }, [id, refresh, reloadPackages]);

  const busy = records.some(item => !terminal.includes(item.status));

  async function removePackage(item: UpgradePackage) {
    Modal.confirm({
      title: t('upgrade.confirmDeletePackage', { name: item.displayName || item.originalName }),
      content: t('upgrade.thisDeletesTheRecordAnd'),
      okText: t('upgrade.delete'),
      cancelText: t('upgrade.cancel'),
      okButtonProps: { danger: true },
      async onOk() {
        await http.delete(`/api/console/maintenance/upgrade/packages/${item.id}`);
        await reloadPackages();
        message.success(t('upgrade.packageDeleted'));
      },
    });
  }

  const handleStarted = useCallback(async (next: UpgradeRecord) => {
    setDialog(undefined);
    selectRecord(next);
    await refresh();
    await reloadPackages();
  }, [refresh, reloadPackages, selectRecord]);

  return <PageContainer className="system-update-page" title={t('upgrade.systemUpgrade')}
                        subTitle={t('upgrade.publishNewReleasesAndRetain')}
                        extra={<UpgradeHeaderExtra version={version} environment={environment}
                                                   maintenance={maintenance} busy={busy}
                                                   loaded={loaded} refreshing={refreshing}
                                                   onRefresh={() => refresh().catch(error => showHttpErrorMessage(error, t('upgrade.couldNotRefreshUpgradeStatus')))}
                                                   onOpenConfig={() => setConfigOpen(true)}/>}>

    <Space direction="vertical" size="large" style={{ width: '100%' }}>
      <Alert type="warning" showIcon message={t('upgrade.rollingBackTheApplicationDoes')}
             description={<>
               {t('upgrade.onlyPublishReleasesWithBackward')}{' '}
               <a href="https://github.com/TAKETODAY/today-blog/blob/main/src/docs/backup-restore.md"
                  target="_blank" rel="noreferrer">{t('upgrade.siteBackupGuide')}</a>
             </>}/>
      {maintenance.status?.enabled && <Alert type="warning" showIcon message={t('upgrade.maintenanceIsActive')}
                                             description={<>{maintenance.status.message || t('upgrade.maintenanceInProgressTryAgain')}{' '}
                                               {t('upgrade.retryAfter', { seconds: maintenance.status.retryAfterSeconds || 120 })}{' '}{maintenance.sourceLabel}</>}/>}
      {disconnected && <Alert type="info" showIcon message={needsLogin ? t('upgrade.sessionExpiredSignInAgain') : t('upgrade.connectionLostRetryingAutomatically')}
                              description={t('upgrade.theTaskRunsIndependentlyOn')}/>}
      <Card>
        <Tabs activeKey={tab} onChange={setTab}
              tabBarExtraContent={tab === 'run'
                  ? <Button type='primary' icon={<UploadOutlined/>} onClick={() => setDialog({ type: 'upload' })}
                            disabled={!loaded}>{t('upgrade.uploadPackage')}</Button>
                  : undefined}
              items={[
                {
                  key: 'run',
                  label: t('upgrade.runUpgrade'),
                  children:
                      <Space direction="vertical" size="large" style={{ width: '100%' }}>
                        <div>
                          <UpgradePackageTable
                              packages={packages}
                              busy={busy}
                              onStart={item => setDialog({ type: 'start', item })}
                              onEdit={item => setDialog({ type: 'edit', item })}
                              onRemove={removePackage}/>
                        </div>
                        {record && <UpgradeTaskProgress record={record}/>}
                      </Space>,
                },
                {
                  key: 'history',
                  label: t('upgrade.upgradeHistory'),
                  children: <UpgradeHistoryTable
                      records={records}
                      loading={refreshing}
                      onRefresh={() => refresh().catch(error => showHttpErrorMessage(error, t('upgrade.couldNotRefreshUpgradeHistory')))}
                      onSelect={selectRecord}/>,
                },
              ]}/>
      </Card>
    </Space>
    <UpgradeConfigModal
        open={configOpen}
        loaded={loaded}
        updaterReady={environment?.updaterReady}
        settings={settings}
        onClose={() => setConfigOpen(false)}/>
    <UploadPackageModal
        open={dialog?.type === 'upload'}
        onClose={() => setDialog(undefined)}
        onUploaded={reloadPackages}/>
    <EditPackageModal
        item={dialog?.type === 'edit' ? dialog.item : undefined}
        onClose={() => setDialog(undefined)}
        onSaved={reloadPackages}/>
    <StartUpgradeModal
        item={dialog?.type === 'start' ? dialog.item : undefined}
        version={version}
        environment={environment}
        loaded={loaded}
        options={options}
        onClose={() => setDialog(undefined)}
        onStarted={handleStarted}/>
    <MaintenanceModal maintenance={maintenance}/>
  </PageContainer>;
}
