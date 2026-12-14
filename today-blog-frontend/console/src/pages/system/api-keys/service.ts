import { http } from '@/utils';

export type ApiKeyScope = string;

export interface ApiKeyItem {
  id: number;
  name: string;
  scopes: ApiKeyScope[];
  createdAt: string;
  lastUsedAt: string | null;
  revokedAt: string | null;
}

export interface CreatedApiKey {
  apiKey: ApiKeyItem;
  value: string;
}

export async function listApiKeys(): Promise<ApiKeyItem[]> {
  const response = await http.get('/api/console/api-keys');
  return response.data;
}

export async function listApiKeyScopes(): Promise<ApiKeyScope[]> {
  const response = await http.get('/api/console/api-keys/scopes');
  return response.data;
}

export async function createApiKey(name: string, scopes: ApiKeyScope[]): Promise<CreatedApiKey> {
  const response = await http.post('/api/console/api-keys', { name, scopes });
  return response.data;
}

export async function revokeApiKey(id: number): Promise<void> {
  await http.post(`/api/console/api-keys/${id}/revoke`);
}

export async function deleteApiKey(id: number): Promise<void> {
  await http.delete(`/api/console/api-keys/${id}`);
}
