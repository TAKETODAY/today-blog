import React from 'react';
import { Form, Input, InputNumber, Select } from 'antd';
import { useSiteTranslation } from '@/utils/use-site-translation';
import { isTimeZone, SITE_TIME_ZONE } from '../../../../../common/site-settings';
import { SMTP_PREFIX } from './mailSettings';
import type { SettingItem } from './types';

export interface SettingDraft {
  setting: SettingItem;
  value: string | null;
  secretAction?: 'keep' | 'replace' | 'clear';
}

interface Props {
  draft: SettingDraft;
  disabled: boolean;
  error?: string;
  onChange: (draft: SettingDraft) => void;
}

const trimmedSettings = new Set([
  'site.cdn', 'site.icp', 'site.policeFiling', 'mail.from', `${SMTP_PREFIX}host`, `${SMTP_PREFIX}username`,
]);

export function serializeSettingValue(setting: SettingItem, value?: string | null) {
  if (value == null) {
    return setting.allowNull ? null : '';
  }
  return trimmedSettings.has(setting.id) ? value.trim() : value;
}

export function validateSettingValue(setting: SettingItem, value: string | null) {
  if (value === null) {
    return setting.allowNull ? undefined : 'settings.enterAValue';
  }
  if (setting.valueType === 'enum' || setting.allowedValues?.length) {
    if (!setting.allowedValues?.includes(value)) {
      return 'settings.selectAllowedValue';
    }
  }
  else if (!value.trim() && !setting.allowNull) {
    return 'settings.enterAValue';
  }
  if (setting.valueType === 'number' && !Number.isFinite(Number(value))) {
    return 'settings.enterAValidNumber';
  }
  if (setting.valueType === 'list' || setting.valueType === 'map') {
    try {
      const parsed = JSON.parse(value);
      const valid = setting.valueType === 'list'
        ? Array.isArray(parsed)
        : parsed !== null && typeof parsed === 'object' && !Array.isArray(parsed);
      if (!valid) {
        return setting.valueType === 'list' ? 'settings.enterAJsonList' : 'settings.enterAJsonMap';
      }
    }
    catch {
      return 'settings.enterAValidJson';
    }
  }
  if (setting.id === SITE_TIME_ZONE && !isTimeZone(value)) {
    return 'settings.enterAValidIANATime';
  }
  return undefined;
}

export default function SettingEditForm({ draft, disabled, error, onChange }: Props) {
  const t = useSiteTranslation();
  const { setting, value, secretAction } = draft;
  const label = setting.name || setting.id;
  const setValue = (nextValue: string | null) => onChange({ ...draft, value: nextValue });

  let input: React.ReactNode;
  if (setting.secret) {
    input = <>
      <Select autoFocus aria-label={label} disabled={disabled} style={{ width: '100%' }} value={secretAction ?? 'keep'}
              onChange={action => onChange({ ...draft, secretAction: action, value: null })} options={[
        { value: 'keep', label: t('settings.secret.keep') },
        { value: 'replace', label: t('settings.secret.replace') },
        ...(setting.configured ? [{ value: 'clear', label: t('settings.secret.clear') }] : []),
      ]}/>
      {secretAction === 'replace' && <Input.Password aria-label={t('settings.secret.newValue')} disabled={disabled}
        autoComplete="new-password" visibilityToggle={false} value={value ?? ''}
        onChange={event => setValue(event.target.value)} style={{ marginTop: 8 }}/>}
    </>;
  }
  else if (setting.valueType === 'enum') {
    const options = setting.enumOptions ?? setting.allowedValues?.map(option => ({ value: option, label: option }));
    input = <Select autoFocus aria-label={label} disabled={disabled} value={value ?? undefined}
                    onChange={setValue} style={{ width: '100%' }} options={options ? [...options] : undefined}/>;
  }
  else if (setting.valueType === 'number') {
    const port = setting.id === `${SMTP_PREFIX}port`;
    input = <InputNumber<string> autoFocus stringMode aria-label={label} disabled={disabled} value={value}
                  onChange={setValue} style={{ width: '100%' }} placeholder={t('settings.enterANumber')}
                  min={port ? '1' : undefined} max={port ? '65535' : undefined} precision={port ? 0 : undefined}/>;
  }
  else if (setting.valueType === 'list' || setting.valueType === 'map') {
    input = <Input.TextArea autoFocus aria-label={label} disabled={disabled} value={value ?? ''}
                            autoSize={{ minRows: 3, maxRows: 10 }} spellCheck={false}
                            placeholder={setting.valueType === 'list' ? '[]' : '{}'}
                            onChange={event => setValue(event.target.value)}/>;
  }
  else {
    const placeholder = setting.allowNull ? t(value === null ? 'settings.nullValue' : 'settings.emptyValue') : t('settings.enterAValue');
    input = <Input autoFocus aria-label={label} disabled={disabled} value={value ?? ''}
                   placeholder={setting.id === SITE_TIME_ZONE ? 'Asia/Shanghai' : placeholder}
                   onChange={event => setValue(event.target.value)}/>;
  }

  return <Form.Item style={{ marginBottom: 0, whiteSpace: 'normal' }}
                    extra={setting.enumOptions?.find(option => option.value === value)?.description}
                    validateStatus={error ? 'error' : undefined} help={error}>
    {input}
  </Form.Item>;
}
