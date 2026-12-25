import { http } from '@/utils/http';
import type { AxiosRequestConfig } from 'axios';
import * as webAuthn from '../../../common/passkeys';

const base = '/api/auth/passkeys';
const localErrors: AxiosRequestConfig = { errorPresentation: 'local' };
const passkeyHttp = {
  get: (url: string) => http.get(url, localErrors),
  post: (url: string, data?: unknown) => http.post(url, data, localErrors),
};

export { getPasskeyAssertion, supportsPasskeys } from '../../../common/passkeys';

export type Passkey = {
  id: number;
  name: string;
  createdAt: string;
  lastUsedAt?: string;
  revokedAt?: string;
};

export type PasskeySettings = { enabled: boolean; rpId: string; origins: string };

export async function getPasskeySettings(): Promise<PasskeySettings> {
  const { data } = await passkeyHttp.get(`${base}/settings`);
  if (typeof data?.enabled !== 'boolean' || typeof data.rpId !== 'string' || typeof data.origins !== 'string') {
    throw new Error('Invalid Passkey settings response');
  }
  return data;
}

export async function savePasskeySettings(settings: PasskeySettings, password: string): Promise<PasskeySettings> {
  return (await http.put(`${base}/settings`, { ...settings, password }, localErrors)).data;
}

export function passkeyStatus(): Promise<{ enabled: boolean; loginAvailable: boolean }> {
  return webAuthn.passkeyStatus(passkeyHttp);
}

export function signInWithPasskey(): Promise<API.CurrentUser | null> {
  return webAuthn.signInWithPasskey(passkeyHttp);
}

export function addPasskey(name: string, password: string): Promise<void> {
  return webAuthn.addPasskey(passkeyHttp, name, password);
}

export async function listPasskeys(): Promise<Passkey[]> {
  return (await passkeyHttp.get(base)).data;
}

export async function removePasskey(id: number, password: string, revoked: boolean) {
  await passkeyHttp.post(`${base}/${id}/${revoked ? 'delete' : 'revoke'}`, { password });
}
