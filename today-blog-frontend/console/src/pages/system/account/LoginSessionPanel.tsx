import { Alert, Button, Card, List, Popconfirm, Space, Tag, Typography } from 'antd';
import { useCallback, useEffect, useState } from 'react';
import { http } from '@/utils/http';
import { format } from '@/utils/site-format';
import { useSiteTranslation } from '@/utils/use-site-translation';

type LoginSession = {
  id: string;
  current: boolean;
  createdAt: string;
  lastAccessAt: string;
  method?: string;
  userAgent?: string;
  ipAddress?: string;
};

const base = '/api/console/sessions';

export default function LoginSessionPanel() {
  const t = useSiteTranslation();
  const [sessions, setSessions] = useState<LoginSession[]>([]);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  const refresh = useCallback(async () => {
    setLoading(true);
    setError('');
    try {
      setSessions((await http.get(base)).data);
    }
    catch {
      setError('session.loadFailed');
    }
    finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void refresh();
  }, [refresh]);

  const revoke = async (id?: string) => {
    setBusy(true);
    setError('');
    try {
      await http.delete(id ? `${base}/${id}` : base);
      await refresh();
    }
    catch {
      setError('session.revokeFailed');
    }
    finally {
      setBusy(false);
    }
  };

  return (
    <Card title={t('session.title')} bordered={false} style={{ marginTop: 24 }} extra={
      <Space wrap>
        <Button disabled={loading || busy} onClick={refresh}>{t('session.refresh')}</Button>
        <Popconfirm title={t('session.confirmOthers')} onConfirm={() => revoke()}>
          <Button danger disabled={loading || busy || !!error || !sessions.some(session => !session.current)}>
            {t('session.revokeOthers')}
          </Button>
        </Popconfirm>
      </Space>
    }>
      <Typography.Paragraph type="secondary">{t('session.hint')}</Typography.Paragraph>
      {error && <Alert type="error" showIcon message={t(error)} />}
      <List<LoginSession> rowKey="id" loading={loading} dataSource={sessions}
                          locale={{ emptyText: t('session.empty') }} renderItem={session => (
        <List.Item actions={session.current ? [] : [
          <Popconfirm key="revoke" title={t('session.confirmRevoke')} onConfirm={() => revoke(session.id)}>
            <Button danger type="link" disabled={busy || loading || !!error}>{t('session.revoke')}</Button>
          </Popconfirm>,
        ]}>
          <List.Item.Meta title={<Space wrap>
            {t(session.method === 'password' ? 'session.password' : session.method === 'passkey' ? 'session.passkey' : 'session.unknown')}
            {session.current && <Tag color="green">{t('session.current')}</Tag>}
          </Space>} description={<Space direction="vertical" size={4} style={{ overflowWrap: 'anywhere' }}>
            <span>{session.userAgent || t('session.unknownDevice')}</span>
            {session.ipAddress && <span>{session.ipAddress}</span>}
            <span>{t('session.created', { time: format(session.createdAt) })}</span>
            <span>{t('session.lastAccess', { time: format(session.lastAccessAt) })}</span>
          </Space>} />
        </List.Item>
      )} />
    </Card>
  );
}
