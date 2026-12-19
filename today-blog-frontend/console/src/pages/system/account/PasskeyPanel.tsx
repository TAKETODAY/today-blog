import React, { useCallback, useEffect, useState } from 'react';
import { Alert, Button, Card, Form, Input, List, Modal, Space, Spin, Switch, Tag, Typography } from 'antd';
import { KeyOutlined } from '@ant-design/icons';
import {
  addPasskey, getPasskeySettings, listPasskeys, removePasskey, savePasskeySettings, supportsPasskeys,
} from '@/services/passkeys';
import type { Passkey, PasskeySettings } from '@/services/passkeys';
import { getLocalHttpErrorPresentation } from '@/utils/error-handler';
import { format } from '@/utils/site-format';
import { useSiteTranslation } from '@/utils/use-site-translation';

type Action = 'add' | 'settings' | { key: Passkey };
type Values = Partial<PasskeySettings> & { name?: string; password: string };

export default function PasskeyPanel() {
  const t = useSiteTranslation();
  const [settings, setSettings] = useState<PasskeySettings>();
  const [settingsError, setSettingsError] = useState<ReturnType<typeof getLocalHttpErrorPresentation> | null>();
  const [statusAttempt, setStatusAttempt] = useState(0);
  const [keys, setKeys] = useState<Passkey[]>([]);
  const [loading, setLoading] = useState(true);
  const [loadFailed, setLoadFailed] = useState<ReturnType<typeof getLocalHttpErrorPresentation>>();
  const [action, setAction] = useState<Action>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<ReturnType<typeof getLocalHttpErrorPresentation>>();
  const [form] = Form.useForm<Values>();
  const supported = supportsPasskeys();

  const refresh = useCallback(async () => {
    setLoading(true);
    setLoadFailed(undefined);
    try {
      setKeys(await listPasskeys());
    }
    catch (failure) {
      setLoadFailed(getLocalHttpErrorPresentation(failure, t('passkey.loadFailed')));
    }
    finally {
      setLoading(false);
    }
  }, [t]);

  useEffect(() => {
    let mounted = true;
    getPasskeySettings().then(config => {
      if (mounted) {
        setSettings(config);
        if (config.enabled) {
          void refresh();
        }
      }
    }).catch(failure => {
      if (mounted) {
        setSettingsError(getLocalHttpErrorPresentation(failure, t('passkey.statusFailed')) ?? null);
      }
    });
    return () => {
      mounted = false;
    };
  }, [refresh, statusAttempt, t]);

  const retryStatus = () => {
    setSettingsError(undefined);
    setStatusAttempt(attempt => attempt + 1);
  };

  const open = (next: Action) => {
    setError(undefined);
    if (next === 'settings' && settings) {
      form.setFieldsValue(settings);
    }
    setAction(next);
  };

  const close = () => {
    form.resetFields();
    setAction(undefined);
  };

  const submit = async (values: Values) => {
    if (!action || busy) {
      return;
    }
    setBusy(true);
    setError(undefined);
    form.setFieldsValue({ password: '' });
    try {
      if (action === 'settings') {
        const { enabled = false, rpId = '', origins = '', password } = values;
        const updated = await savePasskeySettings({ enabled, rpId, origins }, password);
        setSettings(updated);
        close();
        if (updated.enabled) {
          await refresh();
        }
        return;
      }
      if (action === 'add') {
        await addPasskey(values.name!.trim(), values.password);
      }
      else {
        await removePasskey(action.key.id, values.password, !!action.key.revokedAt);
      }
      close();
      await refresh();
    }
    catch (failure) {
      setError(getLocalHttpErrorPresentation(failure, t('passkey.actionFailed')));
    }
    finally {
      setBusy(false);
    }
  };

  if (!settings) {
    return (
      <Card title={t('passkey.title')} bordered={false}>
        {settingsError === undefined && <Spin size="small" />}
        {settingsError && (
          <Alert type="error" showIcon {...settingsError}
                 action={<Button onClick={retryStatus}>{t('passkey.retry')}</Button>} />
        )}
      </Card>
    );
  }

  const actionLabel = t(action === 'settings' ? 'passkey.saveSettings' : action === 'add' ? 'passkey.add'
    : action?.key.revokedAt ? 'passkey.delete' : 'passkey.revoke');
  return (
    <Card title={t('passkey.title')} bordered={false} extra={
      <Space wrap>
        <Button onClick={() => open('settings')} disabled={busy}>{t('passkey.configure')}</Button>
        {settings.enabled && (
          <Button icon={<KeyOutlined />} onClick={() => open('add')} disabled={!supported || loading || busy}>
            {t('passkey.add')}
          </Button>
        )}
      </Space>
    }>
      <Typography.Paragraph type="secondary">{t('passkey.recoveryHint')}</Typography.Paragraph>
      {!settings.enabled && <Alert type="info" showIcon message={t('passkey.disabled')} />}
      {settings.enabled && !supported && <Alert showIcon type="info" message={t('passkey.unsupportedRegistration')} />}
      {settings.enabled && (loadFailed ? (
        <Alert showIcon type="error" {...loadFailed}
               action={<Button onClick={refresh}>{t('passkey.retry')}</Button>} />
      ) : (
        <List<Passkey> dataSource={keys} loading={loading} rowKey="id" locale={{ emptyText: t('passkey.empty') }}
                       renderItem={key => (
                         <List.Item actions={[
                           <Button key="remove" danger type="link" onClick={() => open({ key })} disabled={busy}>
                             {t(key.revokedAt ? 'passkey.delete' : 'passkey.revoke')}
                           </Button>,
                         ]}>
                           <List.Item.Meta title={<Space wrap>{key.name}{key.revokedAt && <Tag>{t('passkey.revoked')}</Tag>}</Space>}
                                           description={<Space size={[16, 4]} wrap>
                                             <span>{t('passkey.created', { time: format(key.createdAt) })}</span>
                                             <span>{t('passkey.lastUsed', { time: format(key.lastUsedAt) || t('passkey.never') })}</span>
                                           </Space>} />
                         </List.Item>
                       )} />
      ))}
      <Modal forceRender open={!!action} title={action === 'settings' ? t('passkey.configure') : actionLabel}
             okText={actionLabel} cancelText={t('errors.cancel')}
             okButtonProps={{ htmlType: 'submit', form: 'passkey-action' }}
             confirmLoading={busy} onCancel={close} closable={!busy}
             keyboard={!busy} maskClosable={false} cancelButtonProps={{ disabled: busy }}>
        {action && typeof action === 'object' && (
          <Typography.Paragraph>{t(action.key.revokedAt ? 'passkey.deleteHint' : 'passkey.revokeHint', { name: action.key.name })}</Typography.Paragraph>
        )}
        {error && <Alert type="error" showIcon {...error} style={{ marginBottom: 16 }} />}
        <Form id="passkey-action" name="passkey-action" form={form} layout="vertical" onFinish={submit} disabled={busy}>
          {action === 'settings' && (
            <>
              <Form.Item name="enabled" label={t('passkey.enable')} valuePropName="checked">
                <Switch aria-label={t('passkey.enable')} />
              </Form.Item>
              <Form.Item name="rpId" label="RP ID" extra={t('passkey.rpIdHint')}>
                <Input maxLength={253} placeholder="blog.example.com" />
              </Form.Item>
              <Form.Item name="origins" label={t('passkey.origins')} extra={t('passkey.originsHint')}>
                <Input.TextArea rows={3} maxLength={8192} placeholder="https://blog.example.com" />
              </Form.Item>
            </>
          )}
          {action === 'add' && (
            <Form.Item name="name" label={t('passkey.name')} rules={[{ required: true, whitespace: true }]}>
              <Input maxLength={80} placeholder={t('passkey.nameExample')} />
            </Form.Item>
          )}
          <Form.Item name="password" label={t('account.currentPassword')} rules={[{ required: true }]}>
            <Input.Password autoComplete="current-password" maxLength={256} />
          </Form.Item>
        </Form>
      </Modal>
    </Card>
  );
}
