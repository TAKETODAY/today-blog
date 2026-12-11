import { http } from '@/utils/http';
import * as webAuthn from '../../../common/passkeys';

const base = '/api/auth/passkeys';

export { supportsPasskeys } from '../../../common/passkeys';

export type Passkey = {
  id: number;
  name: string;
  createdAt: string;
  lastUsedAt?: string;
  revokedAt?: string;
};

export type PasskeySettings = { enabled: boolean; rpId: string; origins: string };

export async function getPasskeySettings(): Promise<PasskeySettings> {
  const { data } = await http.get(`${base}/settings`);
  if (typeof data?.enabled !== 'boolean' || typeof data.rpId !== 'string' || typeof data.origins !== 'string') {
    throw new Error('Invalid Passkey settings response');
  }
  return data;
}

export async function savePasskeySettings(settings: PasskeySettings, password: string): Promise<PasskeySettings> {
  return (await http.put(`${base}/settings`, { ...settings, password })).data;
}

export function passkeyStatus(): Promise<{ enabled: boolean; loginAvailable: boolean }> {
  return webAuthn.passkeyStatus(http);
}

export function signInWithPasskey(): Promise<API.CurrentUser | null> {
  return webAuthn.signInWithPasskey(http);
}

export function addPasskey(name: string, password: string): Promise<void> {
  return webAuthn.addPasskey(http, name, password);
}

export async function listPasskeys(): Promise<Passkey[]> {
  return (await http.get(base)).data;
}

export async function removePasskey(id: number, password: string, revoked: boolean) {
  await http.post(`${base}/${id}/${revoked ? 'delete' : 'revoke'}`, { password });
}
