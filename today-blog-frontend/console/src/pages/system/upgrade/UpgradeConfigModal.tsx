import React from 'react';
import { Modal } from 'antd';
import type { UpgradeSettingsController } from './useUpgradeSettings';
import UpgradeSettingsPanel from './UpgradeSettingsPanel';
import { useSiteTranslation } from '@/utils/use-site-translation';

interface Props {
  open: boolean;
  loaded: boolean;
  updaterReady?: boolean;
  settings: UpgradeSettingsController;
  onClose: () => void;
}

export default function UpgradeConfigModal({
  open, loaded, updaterReady, settings, onClose,
}: Props) {
  const t = useSiteTranslation();
  return <Modal className="upgrade-config-modal" title={t('upgrade.upgradeConfiguration')} open={open} forceRender footer={null}
                width={760} style={{ maxWidth: 'calc(100vw - 32px)', top: 40 }}
                bodyStyle={{ maxHeight: 'calc(100vh - 200px)', overflowY: 'auto' }}
                onCancel={onClose}>
    <UpgradeSettingsPanel
        form={settings.settingsForm}
        loaded={loaded}
        saving={settings.saving}
        updaterReady={updaterReady}
        onSave={settings.saveSettings}/>
  </Modal>;
}
