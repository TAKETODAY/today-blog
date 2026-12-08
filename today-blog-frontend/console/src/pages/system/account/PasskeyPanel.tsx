import React, { useCallback, useEffect, useState } from 'react';
import { Alert, Button, Card, Form, Input, List, Modal, Space, Spin, Tag, Typography } from 'antd';
import { KeyOutlined } from '@ant-design/icons';
import {
  addPasskey, listPasskeys, passkeyStatus, removePasskey, supportsPasskeys,
} from '@/services/passkeys';
import type { Passkey } from '@/services/passkeys';
import { format } from '@/utils/site-format';
import { useSiteTranslation } from '@/utils/use-site-translation';

type Action = 'add' | { key: Passkey };
type Values = { name?: string; password: string };
type Status = 'loading' | 'enabled' | 'disabled' | 'error';

export default function PasskeyPanel() {
  const t = useSiteTranslation();
  const [status, setStatus] = useState<Status>('loading');
  const [statusAttempt, setStatusAttempt] = useState(0);
  const [keys, setKeys] = useState<Passkey[]>([]);
  const [loading, setLoading] = useState(true);
  const [loadFailed, setLoadFailed] = useState(false);
  const [action, setAction] = useState<Action>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [form] = Form.useForm<Values>();
  const supported = supportsPasskeys();

  const refresh = useCallback(async () => {
    setLoading(true);
    setLoadFailed(false);
    try {
      setKeys(await listPasskeys());
    }
    catch {
      setLoadFailed(true);
    }
    finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    let mounted = true;
    passkeyStatus().then(({ enabled }) => {
      if (mounted) {
        setStatus(enabled ? 'enabled' : 'disabled');
        if (enabled) {
          void refresh();
        }
      }
    }).catch(() => {
      if (mounted) {
        setStatus('error');
      }
    });
    return () => {
      mounted = false;
    };
  }, [refresh, statusAttempt]);

  const retryStatus = () => {
    setStatus('loading');
    setStatusAttempt(attempt => attempt + 1);
  };

  const open = (next: Action) => {
    setError('');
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
    setError('');
    form.setFieldsValue({ password: '' });
    try {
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
      setError(failure?.response?.data?.detail || t('passkey.actionFailed'));
    }
    finally {
      setBusy(false);
    }
  };

  if (status !== 'enabled') {
    return (
      <Card title={t('passkey.title')} bordered={false}>
        {status === 'loading' && <Spin size="small" />}
        {status === 'disabled' && (
          <Alert type="info" showIcon message={t('passkey.disabled')}
                 description={t('passkey.enableHint', { setting: 'blog.auth.passkey' })} />
        )}
        {status === 'error' && (
          <Alert type="error" showIcon message={t('passkey.statusFailed')}
                 action={<Button onClick={retryStatus}>{t('passkey.retry')}</Button>} />
        )}
      </Card>
    );
  }

  const actionLabel = t(action === 'add' ? 'passkey.add' : action?.key.revokedAt ? 'passkey.delete' : 'passkey.revoke');
  return (
    <Card title={t('passkey.title')} bordered={false} extra={
      <Button icon={<KeyOutlined />} onClick={() => open('add')} disabled={!supported || loading || busy}>
        {t('passkey.add')}
      </Button>
    }>
      <Typography.Paragraph type="secondary">{t('passkey.recoveryHint')}</Typography.Paragraph>
      {!supported && <Alert showIcon type="info" message={t('passkey.unsupportedRegistration')} />}
      {loadFailed ? (
        <Alert showIcon type="error" message={t('passkey.loadFailed')}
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
      )}
      <Modal open={!!action} title={actionLabel} okText={actionLabel} cancelText={t('errors.cancel')}
             onOk={() => form.submit()} confirmLoading={busy} onCancel={close} closable={!busy}
             keyboard={!busy} maskClosable={false} cancelButtonProps={{ disabled: busy }}>
        {action && action !== 'add' && (
          <Typography.Paragraph>{t(action.key.revokedAt ? 'passkey.deleteHint' : 'passkey.revokeHint', { name: action.key.name })}</Typography.Paragraph>
        )}
        {error && <Alert type="error" showIcon message={error} style={{ marginBottom: 16 }} />}
        <Form form={form} layout="vertical" onFinish={submit} disabled={busy}>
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
