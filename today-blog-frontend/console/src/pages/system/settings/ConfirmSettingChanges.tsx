import React, { useEffect, useState } from 'react';
import { Button, Form, Input, Modal } from 'antd';
import { passkeyStatus, supportsPasskeys } from '@/services/passkeys';
import { useSiteTranslation } from '@/utils/use-site-translation';

interface Props {
  saving: boolean;
  onConfirm: (password: string) => void;
  onConfirmWithPasskey: () => void;
  onCancel: () => void;
}

export default function ConfirmSettingChanges({ saving, onConfirm, onConfirmWithPasskey, onCancel }: Props) {
  const [form] = Form.useForm<{ password: string }>();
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

  const confirm = ({ password }: { password: string }) => {
    if (saving) {
      return;
    }
    form.setFieldsValue({ password: '' });
    onConfirm(password);
  };

  const confirmWithPasskey = () => {
    if (saving || !passkeyAvailable) {
      return;
    }
    form.setFieldsValue({ password: '' });
    onConfirmWithPasskey();
  };

  return (
    <Modal open title={t('settings.secret.confirmChanges')} okText={t('settings.secret.saveWithPassword')}
      cancelText={t('settings.cancel')} onOk={() => form.submit()} onCancel={onCancel}
      confirmLoading={saving} cancelButtonProps={{ disabled: saving }} closable={!saving}
      keyboard={!saving} maskClosable={false}>
      <Form form={form} layout="vertical" disabled={saving} onFinish={confirm}>
        <Form.Item name="password" label={t('settings.secret.password')}
          rules={[{ required: true, whitespace: true, message: t('settings.enterAValue') }]}>
          <Input.Password autoFocus autoComplete="current-password" visibilityToggle={false}/>
        </Form.Item>
      </Form>
      {passkeyAvailable && (
        <Button block htmlType="button" disabled={saving} onClick={confirmWithPasskey}>
          {t('settings.secret.saveWithPasskey')}
        </Button>
      )}
    </Modal>
  );
}
