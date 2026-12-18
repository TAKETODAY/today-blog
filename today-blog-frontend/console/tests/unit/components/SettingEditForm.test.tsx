import React, { act } from 'react';
import { createRoot } from 'react-dom/client';
import SettingEditForm, { SETTING_EDIT_FORM_ID } from '@/pages/system/settings/SettingEditForm';
type SettingItem = import('@/pages/system/settings/types').SettingItem;

jest.mock('@umijs/max', () => ({ useIntl: require('../../site-intl').getTestIntl }));
jest.mock('@/services/passkeys', () => ({ supportsPasskeys: () => false, passkeyStatus: jest.fn() }));

describe('SettingEditForm', () => {
  const actEnvironment = globalThis.IS_REACT_ACT_ENVIRONMENT;
  const matchMedia = window.matchMedia;
  const onSave = jest.fn().mockResolvedValue(undefined);
  const onCancel = jest.fn();
  let container: HTMLDivElement;
  let root = createRoot(document.createElement('div'));

  beforeEach(() => {
    globalThis.IS_REACT_ACT_ENVIRONMENT = true;
    Object.defineProperty(window, 'matchMedia', {
      configurable: true,
      writable: true,
      value: jest.fn(() => ({ matches: false, addListener: jest.fn(), removeListener: jest.fn() })),
    });
    jest.clearAllMocks();
    container = document.createElement('div');
    document.body.appendChild(container);
    root = createRoot(container);
  });

  afterEach(() => {
    act(() => {
      root.unmount();
    });
    container.remove();
    window.matchMedia = matchMedia;
    globalThis.IS_REACT_ACT_ENVIRONMENT = actEnvironment;
  });

  async function render(setting: SettingItem) {
    await act(async () => {
      root.render(<>
        <SettingEditForm setting={setting} saving={false} onSave={onSave} onCancel={onCancel}/>
        <button type="submit" form={SETTING_EDIT_FORM_ID}>保存</button>
      </>);
    });
  }

  async function inputValue(input: HTMLInputElement, value: string) {
    await act(async () => {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')?.set?.call(input, value);
      input.dispatchEvent(new Event('input', { bubbles: true }));
    });
  }

  async function save() {
    await act(async () => {
      container.querySelector<HTMLButtonElement>('button[type="submit"]')?.click();
    });
  }

  it('submits the inline form from the separate action cell and validates the time zone', async () => {
    await render({ name: 'site.timezone', value: 'Asia/Shanghai', valueType: 'string', description: null, open: true });
    const input = container.querySelector<HTMLInputElement>('input')!;
    await inputValue(input, 'invalid-zone');
    await save();
    expect(onSave).not.toHaveBeenCalled();
    expect(container.textContent).toContain('请输入有效的 IANA 时区');

    await inputValue(input, 'UTC');
    await save();
    expect(onSave).toHaveBeenCalledWith({ value: 'UTC' });
  });

  it('requires the current password for secret replacement and clears it after submitting', async () => {
    await render({ name: 'mail.smtp.password', value: null, valueType: 'string', description: null, open: false, secret: true, configured: true });
    await act(async () => {
      container.querySelector('[role="combobox"]')?.dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
    });
    await act(async () => {
      document.querySelector('[title="设置或替换"]')?.dispatchEvent(new MouseEvent('click', { bubbles: true }));
    });
    const replacement = container.querySelector<HTMLInputElement>('input[autocomplete="new-password"]')!;
    const password = container.querySelector<HTMLInputElement>('input[autocomplete="current-password"]')!;
    expect(replacement.value).toBe('');
    await inputValue(replacement, 'replacement');
    await save();
    expect(onSave).not.toHaveBeenCalled();

    await inputValue(password, 'current-password');
    await save();
    expect(onSave).toHaveBeenCalledWith({ secretAction: 'replace', value: 'replacement', password: 'current-password' });
    expect(password.value).toBe('');
  });
});
