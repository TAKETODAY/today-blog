import React, { act } from 'react';
import { createRoot } from 'react-dom/client';
import PasskeyPanel from '@/pages/system/account/PasskeyPanel';
import { http } from '@/utils/http';

jest.mock('@/utils/http', () => ({ http: { get: jest.fn() } }));
jest.mock('@umijs/max', () => ({
  getIntl: require('../../site-intl').getTestIntl,
  useIntl: require('../../site-intl').getTestIntl,
}));

const get = http.get as jest.Mock;
const settingsUrl = '/api/auth/passkeys/settings';
const listUrl = '/api/auth/passkeys';

describe('PasskeyPanel', () => {
  const previous = globalThis.IS_REACT_ACT_ENVIRONMENT;
  let container: HTMLDivElement;
  let root = createRoot(document.createElement('div'));

  beforeEach(() => {
    globalThis.IS_REACT_ACT_ENVIRONMENT = true;
    get.mockReset();
    Object.defineProperty(window, 'matchMedia', {
      configurable: true,
      value: jest.fn().mockReturnValue({ matches: false, addListener: jest.fn(), removeListener: jest.fn() }),
    });
    container = document.createElement('div');
    document.body.appendChild(container);
    root = createRoot(container);
  });

  afterEach(() => {
    act(() => root.unmount());
    container.remove();
    globalThis.IS_REACT_ACT_ENVIRONMENT = previous;
  });

  async function render() {
    await act(async () => {
      root.render(<PasskeyPanel />);
    });
  }

  it('explains why passkeys are unavailable when disabled on the server', async () => {
    get.mockResolvedValueOnce({ data: { enabled: false, rpId: '', origins: '' } });

    await render();

    expect(container.textContent).toContain('此站点尚未启用 Passkey');
    expect(container.textContent).toContain('配置 Passkey');
    expect(container.textContent).not.toContain('添加 Passkey');
    expect(get).toHaveBeenCalledWith(settingsUrl, { errorPresentation: 'local' });
    expect(get).toHaveBeenCalledTimes(1);
  });

  it('shows a retry when status fails and loads the list after retry', async () => {
    get.mockRejectedValueOnce(new Error('Network error'))
      .mockResolvedValueOnce({ data: { enabled: true, rpId: 'localhost', origins: 'http://localhost:8080' } })
      .mockResolvedValueOnce({ data: [] });

    await render();

    expect(container.textContent).toContain('无法确认 Passkey 是否已启用');
    expect(get).toHaveBeenCalledTimes(1);

    const retry = Array.from(container.querySelectorAll('button'))
      .find(button => button.textContent?.replace(/\s/g, '') === '重试');
    expect(retry).toBeDefined();
    await act(async () => {
      retry?.click();
    });

    expect(container.textContent).toContain('还没有添加 Passkey');
    expect(get.mock.calls).toEqual([settingsUrl, settingsUrl, listUrl].map(url => [url, { errorPresentation: 'local' }]));
  });

  it('treats an unexpected response as a status error', async () => {
    get.mockResolvedValueOnce({ data: '<html></html>' });

    await render();

    expect(container.textContent).toContain('无法确认 Passkey 是否已启用');
    expect(get).toHaveBeenCalledTimes(1);
  });
});
