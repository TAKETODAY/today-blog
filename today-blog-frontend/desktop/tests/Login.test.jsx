import React from 'react';
import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Provider } from 'react-redux';
import { createStore } from 'redux';
import { http } from 'core';
import Login from '../src/components/Login';
import { userReducer } from '../src/redux/reducers';
import { userService } from '../src/services';

vi.mock('../src/components/Image', () => ({ default: () => null }));
vi.mock('../src/services', () => ({ userService: { login: vi.fn() } }));

const getCredential = vi.fn();
const session = { id: 42 };
const loginOptions = { data: { publicKey: { challenge: 'AQID', allowCredentials: [{ id: 'BA', type: 'public-key' }] } } };

beforeEach(() => {
  localStorage.setItem('today-blog.locale', 'zh-CN');
  vi.stubGlobal('isSecureContext', true);
  vi.stubGlobal('PublicKeyCredential', class PublicKeyCredential {});
  vi.stubGlobal('matchMedia', vi.fn().mockReturnValue({
    matches: false,
    addListener: vi.fn(),
    removeListener: vi.fn(),
  }));
  Object.defineProperty(navigator, 'credentials', {
    configurable: true,
    value: { get: getCredential },
  });
  vi.spyOn(http, 'get').mockResolvedValue({ data: { enabled: true, loginAvailable: true } });
  vi.spyOn(http, 'post').mockResolvedValueOnce(loginOptions);
});

afterEach(() => {
  cleanup();
  Reflect.deleteProperty(navigator, 'credentials');
  localStorage.clear();
  getCredential.mockReset();
  userService.login.mockReset();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

function renderLogin() {
  const store = createStore((state, action) => ({ user: userReducer(state?.user, action) }));
  render(<Provider store={store}><Login /></Provider>);
  return store;
}

test('signs in with a passkey without entering an email or password', async () => {
  getCredential.mockResolvedValue({
    id: 'credential',
    type: 'public-key',
    getClientExtensionResults: () => ({}),
    response: {
      clientDataJSON: Uint8Array.of(4).buffer,
      authenticatorData: Uint8Array.of(5).buffer,
      signature: Uint8Array.of(251, 255).buffer,
      userHandle: Uint8Array.of(6).buffer,
    },
  });
  http.post.mockResolvedValueOnce({ data: session });
  const store = renderLogin();

  fireEvent.click(await screen.findByRole('button', { name: /使用 Passkey 登录/ }));

  await waitFor(() => expect(store.getState().user.session).toEqual(session));
  expect(getCredential).toHaveBeenCalledWith({
    publicKey: { challenge: Uint8Array.of(1, 2, 3), allowCredentials: [{ id: Uint8Array.of(4), type: 'public-key' }] },
  });
  expect(http.post.mock.calls).toEqual([
    ['/api/auth/passkeys/login/options'],
    ['/api/auth/passkeys/login', {
      id: 'credential', type: 'public-key', clientExtensionResults: {},
      response: { clientDataJSON: 'BA', authenticatorData: 'BQ', signature: '-_8', userHandle: 'Bg' },
    }],
  ]);
});

test('falls back to password sign-in after canceling passkey sign-in', async () => {
  getCredential.mockRejectedValue(new DOMException('Canceled', 'NotAllowedError'));
  userService.login.mockResolvedValue({ data: session });
  const store = renderLogin();

  fireEvent.click(await screen.findByRole('button', { name: /使用 Passkey 登录/ }));

  expect(await screen.findByText(/未能使用 Passkey 登录/)).toBeInTheDocument();
  expect(screen.getByRole('button', { name: /^登\s*录$/ })).toBeEnabled();
  expect(store.getState().user.session).toBeUndefined();
  expect(http.post).toHaveBeenCalledTimes(1);

  fireEvent.change(screen.getByPlaceholderText('邮箱'), { target: { value: 'blogger@example.test' } });
  fireEvent.change(screen.getByPlaceholderText('密码'), { target: { value: 'test password' } });
  fireEvent.submit(screen.getByRole('button', { name: /^登\s*录$/ }).closest('form'));

  await waitFor(() => expect(store.getState().user.session).toEqual(session));
  expect(userService.login).toHaveBeenCalledWith({ email: 'blogger@example.test', password: 'test password' });
});

test('shows the password fallback when WebAuthn is unavailable', async () => {
  vi.stubGlobal('isSecureContext', false);
  renderLogin();

  expect(await screen.findByText(/当前浏览器或连接不支持 Passkey/)).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: /使用 Passkey 登录/ })).not.toBeInTheDocument();
  expect(screen.getByRole('button', { name: /^登\s*录$/ })).toBeEnabled();
});

test('hides Passkey sign-in when all Passkeys are revoked', async () => {
  http.get.mockResolvedValue({ data: { enabled: true, loginAvailable: false } });
  await act(async () => {
    renderLogin();
  });

  expect(screen.queryByText(/没有可用的 Passkey/)).not.toBeInTheDocument();
  expect(screen.queryByRole('button', { name: /使用 Passkey 登录/ })).not.toBeInTheDocument();
  expect(screen.getByRole('button', { name: /^登\s*录$/ })).toBeEnabled();
  expect(getCredential).not.toHaveBeenCalled();
});

test('switches to the password fallback if the last Passkey was revoked after the page loaded', async () => {
  http.post.mockReset().mockResolvedValueOnce({ status: 204 });
  renderLogin();

  fireEvent.click(await screen.findByRole('button', { name: /使用 Passkey 登录/ }));

  await waitFor(() => expect(screen.queryByRole('button', { name: /使用 Passkey 登录/ })).not.toBeInTheDocument());
  expect(screen.queryByText(/没有可用的 Passkey/)).not.toBeInTheDocument();
  expect(screen.queryByText(/未能使用 Passkey 登录/)).not.toBeInTheDocument();
  expect(screen.getByRole('button', { name: /^登\s*录$/ })).toBeEnabled();
  expect(getCredential).not.toHaveBeenCalled();
});
