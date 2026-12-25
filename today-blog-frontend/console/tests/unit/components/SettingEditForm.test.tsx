import React, { act, useState } from 'react';
import { createRoot } from 'react-dom/client';
import ConfirmSecretSetting from '@/pages/system/settings/ConfirmSecretSetting';
import SettingEditForm, { serializeSettingValue, validateSettingValue } from '@/pages/system/settings/SettingEditForm';
import { passkeyStatus, supportsPasskeys } from '@/services/passkeys';
type SettingDraft = import('@/pages/system/settings/SettingEditForm').SettingDraft;
type SettingItem = import('@/pages/system/settings/types').SettingItem;

jest.mock('@umijs/max', () => ({ useIntl: require('../../site-intl').getTestIntl }));
jest.mock('@/services/passkeys', () => ({ supportsPasskeys: jest.fn(), passkeyStatus: jest.fn() }));

describe('SettingEditForm', () => {
  const actEnvironment = globalThis.IS_REACT_ACT_ENVIRONMENT;
  const matchMedia = window.matchMedia;
  const onChange = jest.fn();
  const onConfirm = jest.fn();
  const onConfirmWithPasskey = jest.fn();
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
    jest.mocked(supportsPasskeys).mockReturnValue(false);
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
    function Editor() {
      const [draft, setDraft] = useState<SettingDraft>({ setting, value: setting.value });
      const error = setting.secret ? undefined : validateSettingValue(setting, draft.value ?? '');
      return <SettingEditForm draft={draft} disabled={false} error={error && '请输入有效的 IANA 时区'}
                              onChange={next => {
                                onChange(next);
                                setDraft(next);
                              }}/>;
    }

    await act(async () => {
      root.render(<Editor/>);
    });
  }

  async function inputValue(input: HTMLInputElement, value: string) {
    await act(async () => {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')?.set?.call(input, value);
      input.dispatchEvent(new Event('input', { bubbles: true }));
    });
  }

  it('keeps the time zone draft editable after an invalid value', async () => {
    await render({ id: 'site.timezone', name: '站点时区', value: 'Asia/Shanghai', valueType: 'string', description: null, open: true });
    const input = container.querySelector<HTMLInputElement>('input')!;
    expect(input.getAttribute('aria-label')).toBe('站点时区');
    await inputValue(input, 'invalid-zone');
    expect(container.textContent).toContain('请输入有效的 IANA 时区');

    await inputValue(input, 'UTC');
    expect(container.textContent).not.toContain('请输入有效的 IANA 时区');
    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({ value: 'UTC' }));
  });

  it('validates list and map values by their JSON top-level type', () => {
    const setting = (valueType: 'list' | 'map'): SettingItem => ({
      id: `site.${valueType}`,
      value: valueType === 'list' ? '[]' : '{}',
      valueType,
      description: null,
      open: true,
    });

    expect(validateSettingValue(setting('list'), '["home"]')).toBeUndefined();
    expect(validateSettingValue(setting('list'), '{}')).toBe('settings.enterAJsonList');
    expect(validateSettingValue(setting('list'), '{')).toBe('settings.enterAValidJson');
    expect(validateSettingValue(setting('map'), '{"home":"首页"}')).toBeUndefined();
    expect(validateSettingValue(setting('map'), '[]')).toBe('settings.enterAJsonMap');
    expect(validateSettingValue(setting('map'), '[] trailing')).toBe('settings.enterAValidJson');
  });

  it('uses the setting definition to validate null, blank strings and constrained text', () => {
    const optional: SettingItem = {
      id: 'site.icp', value: '备案号', valueType: 'string', allowNull: true,
      description: null, open: true,
    };
    const required: SettingItem = { ...optional, id: 'site.name', allowNull: false };
    const description: SettingItem = { ...optional, id: 'site.description', value: null };
    const theme: SettingItem = { ...required, id: 'site.theme', allowedValues: ['', 'light', 'dark'] };

    expect(validateSettingValue(optional, null)).toBeUndefined();
    expect(validateSettingValue(optional, '')).toBeUndefined();
    expect(serializeSettingValue(optional, '  ')).toBe('');
    expect(serializeSettingValue(description, ' 简介 ')).toBe(' 简介 ');
    expect(validateSettingValue(required, null)).toBe('settings.enterAValue');
    expect(validateSettingValue(required, '')).toBe('settings.enterAValue');
    expect(validateSettingValue(required, '  ')).toBe('settings.enterAValue');
    expect(validateSettingValue(theme, '')).toBeUndefined();
    expect(validateSettingValue(theme, null)).toBe('settings.enterAValue');
    expect(validateSettingValue(theme, 'unknown')).toBe('settings.selectAllowedValue');
  });

  it('keeps replacement secrets in the row draft and never prefills a saved value', async () => {
    await render({ id: 'mail.smtp.password', value: null, valueType: 'string', description: null, open: false, secret: true, configured: true });
    await act(async () => {
      container.querySelector('[role="combobox"]')?.dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
    });
    await act(async () => {
      document.querySelector('[title="设置或替换"]')?.dispatchEvent(new MouseEvent('click', { bubbles: true }));
    });
    const replacement = container.querySelector<HTMLInputElement>('input[autocomplete="new-password"]')!;
    expect(replacement.value).toBe('');
    await inputValue(replacement, 'replacement');
    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({ secretAction: 'replace', value: 'replacement' }));
  });

  it('requires the current password before confirming sensitive draft changes, then clears it', async () => {
    await act(async () => {
      root.render(<ConfirmSecretSetting busy={false} onConfirm={onConfirm}
        onConfirmWithPasskey={onConfirmWithPasskey} onCancel={onCancel}/>);
    });
    const dialog = document.querySelector('[role="dialog"]')!;
    const button = dialog.querySelector<HTMLButtonElement>('.ant-modal-footer .ant-btn-primary')!;
    const password = dialog.querySelector<HTMLInputElement>('input[autocomplete="current-password"]')!;
    const save = () => act(async () => {
      button.click();
    });

    await save();
    expect(onConfirm).not.toHaveBeenCalled();

    await inputValue(password, 'current-password');
    await save();
    expect(onConfirm).toHaveBeenCalledWith('current-password');
    expect(password.value).toBe('');
    expect(dialog.querySelector('[role="radiogroup"]')).toBeNull();
  });

  it('submits only the selected verification method and clears the password when switching', async () => {
    jest.mocked(supportsPasskeys).mockReturnValue(true);
    jest.mocked(passkeyStatus).mockResolvedValue({ enabled: true, loginAvailable: true });
    await act(async () => {
      root.render(<ConfirmSecretSetting busy={false} onConfirm={onConfirm}
        onConfirmWithPasskey={onConfirmWithPasskey} onCancel={onCancel}/>);
    });

    const dialog = document.querySelector('[role="dialog"]')!;
    const passwordInput = 'input[autocomplete="current-password"]';
    const passwordMethod = dialog.querySelector<HTMLInputElement>('input[type="radio"][value="password"]')!;
    const passkeyMethod = dialog.querySelector<HTMLInputElement>('input[type="radio"][value="passkey"]')!;
    const save = dialog.querySelector<HTMLButtonElement>('.ant-modal-footer .ant-btn-primary')!;
    expect(passwordMethod.checked).toBe(true);
    expect(save.textContent).toBe('使用密码保存');
    await inputValue(dialog.querySelector<HTMLInputElement>(passwordInput)!, 'discarded-password');
    await act(async () => {
      passkeyMethod.click();
    });

    expect(passkeyMethod.checked).toBe(true);
    expect(passwordMethod.checked).toBe(false);
    expect(dialog.querySelector(passwordInput)).toBeNull();
    expect(save.textContent).toBe('使用 Passkey 保存');
    await act(async () => {
      save.click();
    });

    expect(onConfirmWithPasskey).toHaveBeenCalledTimes(1);
    expect(onConfirm).not.toHaveBeenCalled();

    await act(async () => {
      passwordMethod.click();
    });
    const password = dialog.querySelector<HTMLInputElement>(passwordInput)!;
    expect(password.value).toBe('');
    await inputValue(password, 'current-password');
    await act(async () => {
      save.click();
    });
    expect(onConfirm).toHaveBeenCalledWith('current-password');
    expect(onConfirmWithPasskey).toHaveBeenCalledTimes(1);
  });
});
