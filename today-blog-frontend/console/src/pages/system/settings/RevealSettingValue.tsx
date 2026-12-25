import React, { useEffect, useRef, useState } from 'react';
import { Button, message, Modal, Typography } from 'antd';
import ConfirmSecretSetting from './ConfirmSecretSetting';
import { revealSettingValue } from './service';
import type { SettingItem } from './types';
import { showHttpErrorMessage } from '@/utils/error-handler';
import { useSiteTranslation } from '@/utils/use-site-translation';

interface Props {
  setting: SettingItem;
  onClose: () => void;
}

export default function RevealSettingValue({ setting, onClose }: Props) {
  const [result, setResult] = useState<{ value: string | null } | null>(null);
  const [busy, setBusy] = useState(false);
  const requestRef = useRef<AbortController | null>(null);
  const t = useSiteTranslation();
  const name = setting.name || setting.id;

  useEffect(() => {
    return () => {
      requestRef.current?.abort();
    };
  }, []);

  const reveal = async (password?: string) => {
    if (requestRef.current) {
      return;
    }
    const request = new AbortController();
    requestRef.current = request;
    setBusy(true);
    try {
      const response = await revealSettingValue(setting.id, password, request.signal);
      if (request.signal.aborted) {
        return;
      }
      if (!response) {
        message.error(t('settings.secret.passkeyUnavailable'));
        return;
      }
      setResult(response);
    }
    catch (error) {
      if (request.signal.aborted) {
        return;
      }
      if (password === undefined && error?.response?.data?.code === 'auth.invalid_credentials') {
        message.error(t('settings.secret.passkeyVerificationFailed'));
      }
      else {
        showHttpErrorMessage(error, t('settings.secret.revealFailed'));
      }
    }
    finally {
      requestRef.current = null;
      if (!request.signal.aborted) {
        setBusy(false);
      }
    }
  };

  if (!result) {
    return <ConfirmSecretSetting busy={busy} revealName={name} onConfirm={password => void reveal(password)}
      onConfirmWithPasskey={() => void reveal()} onCancel={() => {
        if (!requestRef.current) {
          onClose();
        }
      }}/>;
  }

  return (
    <Modal open width={480} title={name} onCancel={onClose} maskClosable={false}
      footer={<Button type="primary" onClick={onClose}>{t('settings.secret.close')}</Button>}>
      {setting.name && <Typography.Text type="secondary">{setting.id}</Typography.Text>}
      {result.value === null ? (
        <Typography.Paragraph style={{ marginTop: 12 }}>{t('settings.secret.unset')}</Typography.Paragraph>
      ) : (
        <Typography.Paragraph style={{
          marginTop: 12, padding: 12, border: '1px solid #d9d9d9', borderRadius: 4,
          whiteSpace: 'pre-wrap', overflowWrap: 'anywhere', maxHeight: 240, overflowY: 'auto',
        }}>
          {result.value}
        </Typography.Paragraph>
      )}
      <Typography.Text type="secondary">{t('settings.secret.revealHint')}</Typography.Text>
    </Modal>
  );
}
