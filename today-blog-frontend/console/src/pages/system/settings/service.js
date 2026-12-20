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

export async function updateSettingsWithSecrets(batch, password) {
  const url = '/api/console/settings/secret';
  const config = {
    errorPresentation: 'local',
    headers: { 'X-Today-Blog-Secret-Write': '1' },
  };
  if (password !== undefined) {
    await http.put(url, { batch, password }, config);
    return true;
  }
  const result = await http.post(`${url}/options`, { batch }, config);
  if (result.status === 204) {
    return false;
  }
  const assertion = JSON.stringify(await getPasskeyAssertion(result.data));
  await http.put(url, { batch, assertion }, config);
  return true;
}
