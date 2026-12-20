import React, { useEffect, useState } from 'react';
import { Form, Input, Modal, Select } from 'antd';
import { passkeyStatus, supportsPasskeys } from '@/services/passkeys';
import { useSiteTranslation } from '@/utils/use-site-translation';

interface Props {
  saving: boolean;
  onConfirm: (password?: string) => void;
  onCancel: () => void;
}

interface Confirmation {
  verification: 'password' | 'passkey';
  password?: string;
}

export default function ConfirmSettingChanges({ saving, onConfirm, onCancel }: Props) {
  const [form] = Form.useForm<Confirmation>();
  const verification = Form.useWatch('verification', form) ?? 'password';
  const [passkeyAvailable, setPasskeyAvailable] = useState(false);
  const t = useSiteTranslation();

  useEffect(() => {
    if (!supportsPasskeys()) {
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
  }, []);

  const confirm = ({ verification, password }: Confirmation) => {
    if (saving) {
      return;
    }
    form.setFieldsValue({ password: '' });
    onConfirm(verification === 'password' ? password : undefined);
  };

  return <Modal open title={t('settings.secret.confirmChanges')} okText={t('settings.saveAll')}
                cancelText={t('settings.cancel')} onOk={() => form.submit()} onCancel={onCancel}
                confirmLoading={saving} cancelButtonProps={{ disabled: saving }} closable={!saving}
                keyboard={!saving} maskClosable={false}>
    <Form form={form} layout="vertical" initialValues={{ verification: 'password' }} disabled={saving} onFinish={confirm}>
      <Form.Item name="verification" label={t('settings.secret.verify')}>
        <Select options={[
          { value: 'password', label: t('settings.secret.password') },
          ...(passkeyAvailable ? [{ value: 'passkey', label: 'Passkey' }] : []),
        ]}/>
      </Form.Item>
      {verification === 'password' && <Form.Item name="password" label={t('settings.secret.password')} preserve={false}
          rules={[{ required: true, message: t('settings.enterAValue') }]}>
        <Input.Password autoFocus autoComplete="current-password" visibilityToggle={false}/>
      </Form.Item>}
    </Form>
  </Modal>;
}
