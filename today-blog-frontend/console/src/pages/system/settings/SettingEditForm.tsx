import React, { useEffect } from 'react';
import { Form, Input, InputNumber, message, Select } from 'antd';
import { useSiteTranslation } from '@/utils/use-site-translation';
import { isTimeZone, SITE_TIME_ZONE } from '../../../../../common/site-settings';
import { passkeyStatus, supportsPasskeys } from '@/services/passkeys';
import { SMTP_PREFIX } from './mailSettings';
import { SettingItem, SettingValueType } from './types';

export const SETTING_EDIT_FORM_ID = 'setting-edit-form';

export type SettingChange = { value: string } | {
  secretAction: 'replace' | 'clear';
  value?: string;
  password?: string;
};

interface SettingEditFormProps {
  setting: SettingItem;
  saving: boolean;
  onSave: (change: SettingChange) => Promise<void>;
  onCancel: () => void;
}

interface ConvertAndValidateResult {
  valid: boolean;
  converted: string;
}

// 类型校验与转换
const convertAndValidate = (rawValue: string | number, valueType: SettingValueType): ConvertAndValidateResult => {
  switch (valueType) {
    case 'number':
      const num = Number(rawValue);
      if (!Number.isFinite(num)) {
        return { valid: false, converted: '' };
      }
      return { valid: true, converted: String(num) };
    case 'string':
    default:
      return { valid: true, converted: String(rawValue) };
  }
};

const SettingEditForm: React.FC<SettingEditFormProps> = ({ setting, saving, onSave, onCancel }) => {
  const [form] = Form.useForm();
  const currentValue = Form.useWatch('value', form);
  const secretAction = Form.useWatch('secretAction', form);
  const verification = Form.useWatch('verification', form);
  const [passkeyAvailable, setPasskeyAvailable] = React.useState(false);
  const t = useSiteTranslation();
  const secret = setting.secret === true;
  const allowsEmptyValue = setting.name === 'site.policeFiling' || [
    `${SMTP_PREFIX}host`, `${SMTP_PREFIX}from`, `${SMTP_PREFIX}username`,
  ].includes(setting.name);

  useEffect(() => {
    if (!secret || !supportsPasskeys()) {
      return undefined;
    }
    let active = true;
    passkeyStatus().then(status => {
      if (active) {
        setPasskeyAvailable(status.enabled && status.loginAvailable);
      }
    }).catch(() => {
      // Password confirmation remains available.
    });
    return () => {
      active = false;
    };
  }, [secret]);

  const handleSave = async (values: {
    value: string | number;
    secretAction: 'keep' | 'replace' | 'clear';
    verification: 'password' | 'passkey';
    password?: string;
  }) => {
    if (saving) {
      return;
    }
    if (secret) {
      if (values.secretAction === 'keep') {
        onCancel();
        return;
      }
      try {
        await onSave({
          secretAction: values.secretAction,
          value: values.secretAction === 'replace' ? String(values.value) : undefined,
          password: values.verification === 'password' ? values.password : undefined,
        });
      }
      finally {
        form.setFieldsValue({ password: '' });
      }
      return;
    }

    const rawValue = allowsEmptyValue ? String(values.value ?? '').trim() : values.value;
    const { valid, converted } = convertAndValidate(rawValue, setting.valueType);
    if (!valid) {
      message.error(t('settings.enterAValidNumber'));
      return;
    }
    await onSave({ value: converted });
  };

  const renderValueInput = (setting: SettingItem) => {
    const label = setting.label || setting.name;
    if (setting.valueType === 'enum') {
      const options = setting.enumOptions ?? setting.allowedValues?.map(value => ({ value, label: value }));
      return <Select autoFocus aria-label={label} options={options ? [...options] : undefined}/>;
    }
    if (setting.name === SITE_TIME_ZONE) {
      return <Input autoFocus aria-label={label} placeholder="Asia/Shanghai"/>;
    }
    if (setting.name === `${SMTP_PREFIX}port`) {
      return <InputNumber autoFocus aria-label={label} style={{ width: '100%' }} min={1} max={65535} precision={0}/>;
    }
    if (setting.valueType === 'number') {
      return <InputNumber autoFocus aria-label={label} style={{ width: '100%' }} placeholder={t('settings.enterANumber')}/>;
    }
    return <Input autoFocus aria-label={label} placeholder={t('settings.enterAValue')}/>;
  };

  return (
    <Form id={SETTING_EDIT_FORM_ID} form={form} layout="vertical" size="middle" disabled={saving}
          style={{ whiteSpace: 'normal' }}
          initialValues={{ value: secret ? '' : setting.value, secretAction: 'keep', verification: 'password' }}
          onFinish={handleSave}>
      {secret ? <>
        <Form.Item name="secretAction" style={{ marginBottom: 0 }}>
          <Select autoFocus aria-label={t('settings.value')} options={[
            { value: 'keep', label: t('settings.secret.keep') },
            { value: 'replace', label: t('settings.secret.replace') },
            ...(setting.configured ? [{ value: 'clear', label: t('settings.secret.clear') }] : []),
          ]}/>
        </Form.Item>
        {secretAction === 'replace' &&
          <Form.Item label={t('settings.secret.newValue')} name="value" preserve={false}
                     style={{ marginBlock: 8 }}
                     rules={[{ required: true, message: t('settings.enterAValue') }]}>
            <Input.Password autoComplete="new-password" visibilityToggle={false}/>
          </Form.Item>}
        {secretAction && secretAction !== 'keep' && <>
          <Form.Item label={t('settings.secret.verify')} name="verification" style={{ marginBlock: 8 }}>
            <Select options={[
              { value: 'password', label: t('settings.secret.password') },
              ...(passkeyAvailable ? [{ value: 'passkey', label: 'Passkey' }] : []),
            ]}/>
          </Form.Item>
          {verification === 'password' &&
            <Form.Item label={t('settings.secret.password')} name="password" preserve={false}
                       style={{ marginBottom: 0 }}
                       rules={[{ required: true, message: t('settings.enterAValue') }]}>
              <Input.Password autoComplete="current-password" visibilityToggle={false}/>
            </Form.Item>}
        </>}
      </> : <Form.Item name="value" style={{ marginBottom: 0 }}
                 extra={setting.enumOptions?.find(option => option.value === currentValue)?.description}
                 rules={[
                   ...(setting.valueType === 'enum' ? [{
                     validator: (_, value) => setting.allowedValues?.includes(value) ? Promise.resolve()
                       : Promise.reject(new Error(t('settings.selectAllowedValue'))),
                   }] : [{ required: !allowsEmptyValue, message: t('settings.enterAValue') }]),
                   ...(setting.name === SITE_TIME_ZONE ? [{
                     validator: (_, value) => !value || isTimeZone(value) ? Promise.resolve()
                       : Promise.reject(new Error(t('settings.enterAValidIANATime'))),
                   }] : []),
                 ]}>
        {renderValueInput(setting)}
      </Form.Item>}
    </Form>
  );
};

export default SettingEditForm;
