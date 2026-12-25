/*
 * Copyright 2017 - 2026 the original author or authors.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see [https://www.gnu.org/licenses/]
 */

import { extractData, http } from '@/utils'
import { getPasskeyAssertion } from '@/services/passkeys';

export async function queryGroups() {
  return http.get('/api/console/settings/groups').then(extractData)
}

export async function querySettings({ group, name }) {
  const data = await http.get('/api/console/settings', { params: { group, name } }).then(extractData);
  return { data, success: true };
}

export async function updateSettings(changes) {
  await http.put('/api/console/settings/batch', changes, { errorPresentation: 'local' });
}

export async function restoreDefaultSetting(setting) {
  await http.put('/api/console/settings/default', setting, { errorPresentation: 'local' });
}

const secretSettingsUrl = '/api/console/settings/secret';

async function secretConfirmation(url, body, password, config) {
  if (password !== undefined) {
    return { password };
  }
  const result = await http.post(`${url}/options`, body, config);
  if (result.status === 204) {
    return null;
  }
  return { assertion: JSON.stringify(await getPasskeyAssertion(result.data, config.signal)) };
}

export async function updateSettingsWithSecrets(batch, password) {
  const config = {
    errorPresentation: 'local',
    headers: { 'X-Today-Blog-Secret-Write': '1' },
  };
  const confirmation = await secretConfirmation(secretSettingsUrl, { batch }, password, config);
  if (!confirmation) {
    return false;
  }
  await http.put(secretSettingsUrl, { batch, ...confirmation }, config);
  return true;
}

export async function revealSettingValue(id, password, signal) {
  const url = `${secretSettingsUrl}/reveal`;
  const config = {
    errorPresentation: 'local',
    headers: { 'X-Today-Blog-Secret-Read': '1' },
    signal,
  };
  const confirmation = await secretConfirmation(url, { id }, password, config);
  if (!confirmation) {
    return null;
  }
  const { data } = await http.post(url, { id, ...confirmation }, config);
  if (data?.value !== null && typeof data?.value !== 'string') {
    throw new Error('Invalid secret setting response');
  }
  return { value: data.value };
}
