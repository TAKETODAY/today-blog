import React, { useEffect } from 'react';
import { Form, Input, InputNumber, message, Modal, Select, Switch } from 'antd';
import { isAxiosError } from 'axios';
import { useSiteTranslation } from '@/utils/use-site-translation';
import { isTimeZone, localeOptions, SITE_LOCALE, SITE_TIME_ZONE } from '../../../../../common/site-settings';
import { SMTP_PASSWORD, SMTP_PREFIX } from './mailSettings';
import { updateSetting } from './service';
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
  const [saving, setSaving] = React.useState(false);
  const t = useSiteTranslation();
  const isSiteSetting = setting?.name === SITE_LOCALE || setting?.name === SITE_TIME_ZONE;
  const isPoliceFiling = setting?.name === 'site.policeFiling';
  const isSmtp = setting?.name.startsWith(SMTP_PREFIX);
  const isSmtpPassword = setting?.name === SMTP_PASSWORD;
  const allowsEmptyValue = isPoliceFiling || [
    `${SMTP_PREFIX}host`, `${SMTP_PREFIX}from`, `${SMTP_PREFIX}username`,
  ].includes(setting?.name ?? '');

  useEffect(() => {
    if (setting && visible) {
      form.setFieldsValue({ ...setting, value: isSmtpPassword ? '' : setting.value });
    }
  }, [setting, visible, form, isSmtpPassword]);

  const handleSave = async () => {
    if (!setting) {
      return;
    }
    const values = await form.validateFields().catch(() => null);
    if (!values) {
      return;
    }
    try {
      const { value: rawValue, description, open } = values;
      const { valueType, name } = setting;

      const { valid, converted } = convertAndValidate(allowsEmptyValue ? (rawValue ?? '').trim() : rawValue, valueType);
      if (!valid) {
        message.error(t('settings.enterAValidNumber'));
        return;
      }

      setSaving(true);
      const updated = { ...setting, name, value: converted, description, open: isSiteSetting || (!isSmtp && open), valueType };
      await updateSetting({ name, value: converted, open: updated.open });
      message.success(t('settings.saved'));
      onSuccess?.(isSmtpPassword ? { ...updated, value: '' } : updated);
    }
    catch (error) {
      if (isSmtp) {
        const detail = isAxiosError(error) ? error.response?.data?.detail : undefined;
        message.error(typeof detail === 'string' && detail ? detail : t('settings.smtp.saveFailed'));
      }
      else {
        console.error('Could not save setting', error);
      }
    }
    finally {
      if (isSmtpPassword) {
        form.setFieldsValue({ value: '' });
      }
      setSaving(false);
    }
  };

  const enumLabel = (name: string, value: string) => {
    if (name === SITE_LOCALE) {
      return localeOptions.find(option => option.value === value)?.label ?? value;
    }
    if (name === `${SMTP_PREFIX}security`) {
      switch (value) {
        case 'ssl':
          return 'SSL/TLS';
        case 'starttls':
          return 'STARTTLS';
        case 'none':
          return t('settings.smtp.noEncryption');
      }
    }
    return value;
  };

  const renderValueInput = (setting: SettingItem) => {
    if (setting.valueType === 'enum') {
      return <Select options={setting.allowedValues?.map(value => ({ value, label: enumLabel(setting.name, value) }))}/>;
    }
    if (setting.name === SITE_TIME_ZONE) {
      return <Input placeholder="Asia/Shanghai"/>;
    }
    if (isSmtpPassword) {
      return <Input.Password autoComplete="new-password" placeholder={t('settings.smtp.passwordPlaceholder')}/>;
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
          title={t('settings.editSetting')}
          visible={visible}
          onCancel={onCancel}
          width={600}
          onOk={handleSave}
          confirmLoading={saving}
      >
        <Form form={form} layout="vertical">
          <Form.Item label={t('settings.settingName')}>
            <Input value={setting.name} disabled/>
          </Form.Item>
          <Form.Item label={t('settings.value')} name="value" {...(setting.valueType === 'bool' ? {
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
          </Form.Item>
          <Form.Item label={t('settings.description')} name="description">
            <Input.TextArea rows={3} readOnly/>
          </Form.Item>
          <Form.Item label={t('settings.visibility')} name="open" valuePropName="checked">
            <Switch disabled={isSiteSetting || isSmtp} checkedChildren={t('settings.public')} unCheckedChildren={t('settings.internal')}/>
          </Form.Item>
        </Form>
      </Modal>
  );
};

export default SettingEditModal;
