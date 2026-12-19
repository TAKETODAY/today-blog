import { useCallback, useState } from 'react';
import { Form, message } from 'antd';
import type { FormInstance } from 'antd';
import { http } from '@/utils/http';
import { siteText as t } from '@/utils/site-i18n';
import type { Options } from './types';
import { parseOptions, requestOptions } from './utils';

export interface UpgradeSettingsController {
  settingsForm: FormInstance<Options>;
  saving: boolean;
  apply: (options: Options) => void;
  saveSettings: () => Promise<void>;
}

export function useUpgradeSettings(): UpgradeSettingsController {
  const [settingsForm] = Form.useForm<Options>();
  const [saving, setSaving] = useState(false);

  const apply = useCallback((options: Options) => {
    settingsForm.setFieldsValue(options);
  }, [settingsForm]);

  async function saveSettings() {
    const options = await settingsForm.validateFields();
    setSaving(true);
    try {
      const response = await http.put('/api/console/maintenance/upgrade/settings', requestOptions(options));
      settingsForm.setFieldsValue(parseOptions(response.data));
      message.success(t('upgrade.defaultsSavedCurrentUpgradeParameters'));
    }
    finally {
      setSaving(false);
    }
  }

  return { settingsForm, saving, apply, saveSettings };
}
