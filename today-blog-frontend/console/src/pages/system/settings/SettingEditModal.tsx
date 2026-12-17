import React, { useEffect } from 'react';
import { Form, Input, InputNumber, message, Modal, Select, Switch, Typography } from 'antd';
import { showHttpErrorMessage } from '@/utils/error-handler';
import { useSiteTranslation } from '@/utils/use-site-translation';
import { isTimeZone, SITE_TIME_ZONE } from '../../../../../common/site-settings';
import { passkeyStatus, supportsPasskeys } from '@/services/passkeys';
import { SMTP_PREFIX } from './mailSettings';
import { updateSecretSetting, updateSetting } from './service';
import { SettingItem, SettingValueType } from './types';


interface SettingEditModalProps {
  visible: boolean;
  setting: SettingItem | null;
  onSuccess?: (setting: SettingItem) => void;
  onCancel: () => void;
}

interface ConvertAndValidateResult {
  valid: boolean;
  converted: string;
}

// 类型校验与转换
const convertAndValidate = (rawValue: any, valueType: SettingValueType): ConvertAndValidateResult => {
  switch (valueType) {
    case 'bool':
      const boolValue = typeof rawValue === 'boolean' ? rawValue : rawValue === 'true';
      return { valid: true, converted: boolValue ? 'true' : 'false' };
    case 'number':
      const num = Number(rawValue);
      if (isNaN(num)) {
        return { valid: false, converted: '' };
      }
      return { valid: true, converted: String(num) };
    case 'string':
    default:
      return { valid: true, converted: String(rawValue) };
  }
};

const SettingEditModal: React.FC<SettingEditModalProps> = ({ visible, setting, onSuccess, onCancel }) => {
  const [form] = Form.useForm();
  const currentValue = Form.useWatch('value', form);
  const secretAction = Form.useWatch('secretAction', form);
  const verification = Form.useWatch('verification', form);
  const [saving, setSaving] = React.useState(false);
  const [passkeyAvailable, setPasskeyAvailable] = React.useState(false);
  const t = useSiteTranslation();
  const isPoliceFiling = setting?.name === 'site.policeFiling';
  const isSmtp = setting?.name.startsWith(SMTP_PREFIX);
  const secret = setting?.secret === true;
  const allowsEmptyValue = isPoliceFiling || [
    `${SMTP_PREFIX}host`, `${SMTP_PREFIX}from`, `${SMTP_PREFIX}username`,
  ].includes(setting?.name ?? '');

  useEffect(() => {
    if (setting && visible) {
      form.setFieldsValue({ value: secret ? '' : setting.value, secretAction: 'keep', verification: 'password', password: '' });
    }
    else if (secret) {
      form.setFieldsValue({ value: '', password: '' });
    }
  }, [setting, visible, form, secret]);

  useEffect(() => {
    setPasskeyAvailable(false);
    if (!visible || !secret || !supportsPasskeys()) {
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
  }, [visible, secret]);

  const handleSave = async () => {
    if (!setting) {
      return;
    }
    if (secret && secretAction === 'keep') {
      onCancel();
      return;
    }
    const values = await form.validateFields().catch(() => null);
    if (!values) {
      return;
    }
    try {
      const { value: rawValue } = values;
      const { valueType, name } = setting;

      if (secret) {
        setSaving(true);
        const action = values.secretAction;
        const change = action === 'replace' ? { name, action, value: rawValue } : { name, action };
        const saved = await updateSecretSetting(change, values.verification === 'password' ? values.password : undefined);
        if (!saved) {
          message.error(t('settings.secret.passkeyUnavailable'));
          return;
        }
        message.success(t('settings.saved'));
        onSuccess?.({ ...setting, configured: action === 'replace' });
        return;
      }

      const { valid, converted } = convertAndValidate(allowsEmptyValue ? (rawValue ?? '').trim() : rawValue, valueType);
      if (!valid) {
        message.error(t('settings.enterAValidNumber'));
        return;
      }

      setSaving(true);
      await updateSetting({ name, value: converted });
      message.success(t('settings.saved'));
      onSuccess?.({ ...setting, value: converted });
    }
    catch (error) {
      if (secret) {
        showHttpErrorMessage(error, t('settings.secret.saveFailed'));
      }
      else if (isSmtp) {
        showHttpErrorMessage(error, t('settings.smtp.saveFailed'));
      }
      else {
        console.error('Could not save setting', error);
      }
    }
    finally {
      if (secret) {
        form.setFieldsValue({ password: '' });
      }
      setSaving(false);
    }
  };

  const renderValueInput = (setting: SettingItem) => {
    if (setting.valueType === 'enum') {
      const options = setting.enumOptions ?? setting.allowedValues?.map(value => ({ value, label: value }));
      return <Select options={options ? [...options] : undefined}/>;
    }
    if (setting.name === SITE_TIME_ZONE) {
      return <Input placeholder="Asia/Shanghai"/>;
    }
    if (setting.name === `${SMTP_PREFIX}port`) {
      return <InputNumber style={{ width: '100%' }} min={1} max={65535} precision={0}/>;
    }
    if (setting.valueType === 'bool') {
      return <Switch checkedChildren={t('settings.on')} unCheckedChildren={t('settings.off')}/>;
    }
    if (setting.valueType === 'number') {
      return <InputNumber style={{ width: '100%' }} placeholder={t('settings.enterANumber')}/>;
    }
    return <Input placeholder={t('settings.enterAValue')}/>;
  };

  if (!setting) {
    return <></>
  }

  return (
      <Modal
          title={setting.label ? t('settings.editNamedSetting', { label: setting.label }) : t('settings.editSetting')}
          visible={visible}
          onCancel={onCancel}
          cancelButtonProps={{ disabled: saving }}
          closable={!saving}
          maskClosable={!saving}
          keyboard={!saving}
          width={600}
          onOk={handleSave}
          confirmLoading={saving}
      >
        {setting.description && (
            <Typography.Paragraph type="secondary" style={{ marginBottom: 16 }}>
              {setting.description}
            </Typography.Paragraph>
        )}
        <Form form={form} layout="vertical">
          <Form.Item label={t('settings.settingKey')}>
            <Typography.Text code copyable>{setting.name}</Typography.Text>
          </Form.Item>
          {secret ? <>
            <Form.Item label={t('settings.value')} name="secretAction">
              <Select disabled={saving} options={[
                { value: 'keep', label: t('settings.secret.keep') },
                { value: 'replace', label: t('settings.secret.replace') },
                ...(setting.configured ? [{ value: 'clear', label: t('settings.secret.clear') }] : []),
              ]}/>
            </Form.Item>
            {secretAction === 'replace' &&
                <Form.Item label={t('settings.secret.newValue')} name="value" preserve={false}
                           rules={[{ required: true, message: t('settings.enterAValue') }]}>
                  <Input.Password disabled={saving} autoComplete="new-password" visibilityToggle={false}/>
                </Form.Item>}
            {secretAction !== 'keep' && <>
              <Form.Item label={t('settings.secret.verify')} name="verification">
                <Select disabled={saving} options={[
                  { value: 'password', label: t('settings.secret.password') },
                  ...(passkeyAvailable ? [{ value: 'passkey', label: 'Passkey' }] : []),
                ]}/>
              </Form.Item>
              {verification === 'password' &&
                  <Form.Item label={t('settings.secret.password')} name="password" preserve={false}
                             rules={[{ required: true, message: t('settings.enterAValue') }]}>
                    <Input.Password disabled={saving} autoComplete="current-password" visibilityToggle={false}/>
                  </Form.Item>}
            </>}
          </> : <Form.Item label={t('settings.value')} name="value"
                     extra={setting.enumOptions?.find(option => option.value === currentValue)?.description}
                     {...(setting.valueType === 'bool' ? {
            getValueProps: value => ({ checked: value === 'true' }),
            normalize: checked => checked ? 'true' : 'false',
          } : {})} rules={[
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
          <Form.Item label={t('settings.visibility')}>
            <Switch disabled checked={setting.open} checkedChildren={t('settings.public')} unCheckedChildren={t('settings.internal')}/>
          </Form.Item>
        </Form>
      </Modal>
  );
};

export default SettingEditModal;
