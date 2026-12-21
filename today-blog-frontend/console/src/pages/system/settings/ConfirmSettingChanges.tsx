import React, { useEffect, useState } from 'react';
import { Form, Input, Modal, Radio, Typography } from 'antd';
import { passkeyStatus, supportsPasskeys } from '@/services/passkeys';
import { useSiteTranslation } from '@/utils/use-site-translation';

interface Props {
  saving: boolean;
  onConfirm: (password: string) => void;
  onConfirmWithPasskey: () => void;
  onCancel: () => void;
}

interface Confirmation {
  method?: 'password' | 'passkey';
  password?: string;
}

const methodOptionStyle: React.CSSProperties = { flex: 1, textAlign: 'center' };

export default function ConfirmSettingChanges({ saving, onConfirm, onConfirmWithPasskey, onCancel }: Props) {
  const [form] = Form.useForm<Confirmation>();
  const [passkeyAvailable, setPasskeyAvailable] = useState(false);
  const method = Form.useWatch('method', form);
  const passkeySelected = passkeyAvailable && method === 'passkey';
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

  const confirm = ({ method, password }: Confirmation) => {
    if (saving) {
      return;
    }
    if (method === 'passkey' && passkeyAvailable) {
      onConfirmWithPasskey();
    }
    else if (password) {
      form.setFieldsValue({ password: '' });
      onConfirm(password);
    }
  };

  return (
    <Modal open width={440} title={t('settings.secret.confirmChanges')}
      okText={t(passkeySelected ? 'settings.secret.saveWithPasskey' : 'settings.secret.saveWithPassword')}
      cancelText={t('settings.cancel')} onOk={() => form.submit()} onCancel={onCancel}
      confirmLoading={saving} cancelButtonProps={{ disabled: saving }} closable={!saving}
      keyboard={!saving} maskClosable={false}>
      <Form form={form} initialValues={{ method: 'password' }} layout="vertical" disabled={saving} onFinish={confirm}>
        {passkeyAvailable && (
          <div role="radiogroup" aria-label={t('settings.secret.verificationMethod')}>
            <Form.Item name="method" style={{ marginBottom: 16 }}>
              <Radio.Group name="settings-confirmation-method" buttonStyle="solid"
                style={{ display: 'flex' }} disabled={saving}>
                <Radio.Button value="password" style={methodOptionStyle}>{t('settings.secret.passwordMethod')}</Radio.Button>
                <Radio.Button value="passkey" style={methodOptionStyle}>Passkey</Radio.Button>
              </Radio.Group>
            </Form.Item>
          </div>
        )}
        {passkeySelected ? (
          <Typography.Paragraph type="secondary" style={{ marginBottom: 0 }}>
            {t('settings.secret.passkeyHint')}
          </Typography.Paragraph>
        ) : (
          <Form.Item name="password" label={t('settings.secret.password')} preserve={false} style={{ marginBottom: 0 }}
            rules={[{ required: true, whitespace: true, message: t('settings.enterAValue') }]}>
            <Input.Password autoFocus={!passkeyAvailable} autoComplete="current-password" visibilityToggle={false}/>
          </Form.Item>
        )}
      </Form>
    </Modal>
  );
}
