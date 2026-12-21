import React, { act } from 'react';
import { createRoot } from 'react-dom/client';
import Settings from '@/pages/system/settings';
import { queryGroups, querySettings, restoreDefaultSetting, revealSettingValue } from '@/pages/system/settings/service';
import { passkeyStatus, supportsPasskeys } from '@/services/passkeys';
import { applySiteSettings } from '@/utils/site-display';
import { showHttpErrorMessage } from '@/utils/error-handler';

jest.mock('@umijs/max', () => ({
  useIntl: require('../../site-intl').getTestIntl,
  useLocation: () => ({ pathname: '/system/settings', search: '', hash: '' }),
  Link: ({ to, children }) => <a href={to}>{children}</a>,
}));
jest.mock('@ant-design/pro-layout', () => ({ PageContainer: ({ children }) => <div>{children}</div> }));
jest.mock('@ant-design/pro-table', () => {
  const { useEffect, useImperativeHandle, useState } = require('react');
  return ({ actionRef, columns, params, request, rowKey }) => {
    const [rows, setRows] = useState([]);
    const reload = async () => {
      const { data } = await request(params);
      setRows(data);
    };
    useImperativeHandle(actionRef, () => ({ reload }));
    useEffect(() => {
      void reload();
    }, []);
    return <div>{rows.map(row => <div key={row[rowKey]} data-setting={row[rowKey]}>
      {columns.map(column => <div key={column.key} data-column={column.key}>{column.render?.(null, row)}</div>)}
    </div>)}</div>;
  };
});
jest.mock('@/pages/system/settings/service', () => ({
  queryGroups: jest.fn(), querySettings: jest.fn(), restoreDefaultSetting: jest.fn(), revealSettingValue: jest.fn(),
}));
jest.mock('@/services/passkeys', () => ({ supportsPasskeys: jest.fn(), passkeyStatus: jest.fn() }));
jest.mock('@/utils/site-display', () => ({ applySiteSettings: jest.fn() }));
jest.mock('@/utils/error-handler', () => ({ showHttpErrorMessage: jest.fn() }));

describe('System setting actions', () => {
  const previous = globalThis.IS_REACT_ACT_ENVIRONMENT;
  const matchMedia = window.matchMedia;
  let container: HTMLDivElement;
  let root: import('react-dom/client').Root;
  let value: string;

  beforeEach(async () => {
    jest.clearAllMocks();
    jest.mocked(supportsPasskeys).mockReturnValue(false);
    globalThis.IS_REACT_ACT_ENVIRONMENT = true;
    Object.defineProperty(window, 'matchMedia', {
      configurable: true,
      writable: true,
      value: jest.fn(() => ({ matches: false, addListener: jest.fn(), removeListener: jest.fn() })),
    });
    value = 'Asia/Tokyo';
    jest.mocked(queryGroups).mockResolvedValue([{ id: 'site', count: 2 }]);
    jest.mocked(querySettings).mockImplementation(async () => ({ success: true, data: [
      { id: 'site.timezone', name: '站点时区', value, valueType: 'string', hasDefault: true, defaultValue: 'Asia/Shanghai' },
      {
        id: 'site.locale', value: 'zh-CN', valueType: 'enum', hasDefault: true, defaultValue: 'zh-CN',
        enumOptions: [
          { name: 'EN_US', value: 'en-US', label: '英语', description: '使用美式英语' },
          { name: 'ZH_CN', value: 'zh-CN', label: '简体中文', description: '使用简体中文' },
        ],
      },
      { id: 'legacy', value: 'existing', valueType: 'string', hasDefault: false },
      { id: 'mail.smtp.password', name: 'SMTP 密码', valueType: 'string', secret: true, configured: true, hasDefault: false },
      { id: 'unconfigured.secret', valueType: 'string', secret: true, configured: false, hasDefault: false },
      { id: 'auth.passkey.enabled', value: 'true', valueType: 'bool', hasDefault: true, defaultValue: 'false' },
    ] }));
    jest.mocked(restoreDefaultSetting).mockImplementation(async () => {
      value = 'Asia/Shanghai';
    });
    container = document.createElement('div');
    document.body.appendChild(container);
    root = createRoot(container);
    await act(async () => {
      root.render(<Settings/>);
    });
  });

  afterEach(() => {
    act(() => {
      root.unmount();
    });
    container.remove();
    window.matchMedia = matchMedia;
    globalThis.IS_REACT_ACT_ENVIRONMENT = previous;
  });

  function findButton(label: string, scope: ParentNode) {
    return Array.from(scope.querySelectorAll('button')).find(item => item.textContent?.replace(/\s/g, '') === label);
  }

  async function click(label: string, scope: ParentNode) {
    const button = findButton(label, scope);
    expect(button).toBeDefined();
    await act(async () => {
      button!.click();
    });
  }

  it('shows the matching enum option label and description in the value column', () => {
    const cell = container.querySelector('[data-setting="site.locale"] [data-column="value"]');
    expect(cell?.textContent).toBe('简体中文 — 使用简体中文');
  });

  it('shows a disabled restore action for unchanged, undeclared, secret and dedicated settings', () => {
    for (const name of ['site.locale', 'legacy', 'mail.smtp.password', 'auth.passkey.enabled']) {
      const row = container.querySelector(`[data-setting="${name}"]`)!;
      expect(findButton('恢复默认', row)?.disabled).toBe(true);
    }
    expect(findButton('恢复默认', container.querySelector('[data-setting="site.timezone"]')!)?.disabled).toBe(false);
  });

  it('highlights the change, cancels without writing, and reads back the confirmed default', async () => {
    await click('恢复默认', container);
    const dialog = document.querySelector('[role="dialog"]');
    expect(dialog?.textContent).toContain('站点时区');
    expect(dialog?.textContent).toContain('当前值Asia/Tokyo');
    expect(dialog?.textContent).toContain('默认值Asia/Shanghai');
    expect(dialog?.querySelector('del')?.textContent).toBe('Tokyo');
    expect(dialog?.querySelector('ins')?.textContent).toBe('Shanghai');
    expect(restoreDefaultSetting).not.toHaveBeenCalled();
    await click('取消', dialog!);
    expect(restoreDefaultSetting).not.toHaveBeenCalled();

    await click('恢复默认', container);
    await click('确认恢复', document.querySelector('[role="dialog"]')!);
    expect(restoreDefaultSetting).toHaveBeenCalledWith({ id: 'site.timezone', currentValue: 'Asia/Tokyo', defaultValue: 'Asia/Shanghai' });
    expect(applySiteSettings).toHaveBeenCalledWith({ 'site.timezone': 'Asia/Shanghai' });
    expect(container.textContent).toContain('Asia/Shanghai');
    expect(findButton('恢复默认', container.querySelector('[data-setting="site.timezone"]')!)?.disabled).toBe(true);
  });

  it('keeps the preview open when saving fails', async () => {
    const error = new Error('write failed');
    jest.mocked(restoreDefaultSetting).mockRejectedValueOnce(error);
    await click('恢复默认', container);
    await click('确认恢复', document.querySelector('[role="dialog"]')!);
    expect(showHttpErrorMessage).toHaveBeenCalledWith(error, '无法恢复默认值，请重试');
    expect(document.querySelector('[role="dialog"]')?.textContent).toContain('当前值Asia/Tokyo');
    expect(container.textContent).toContain('Asia/Tokyo');
  });

  it('reveals a configured secret after password confirmation and requires confirmation again after closing', async () => {
    const row = container.querySelector('[data-setting="mail.smtp.password"]')!;
    const unconfigured = container.querySelector('[data-setting="unconfigured.secret"]')!;
    expect(findButton('查看', unconfigured)).toBeUndefined();
    expect(findButton('查看', container.querySelector('[data-setting="site.timezone"]')!)).toBeUndefined();
    jest.mocked(revealSettingValue).mockResolvedValue({ value: 'saved-secret-fixture' });

    await click('查看', row);
    const dialog = document.querySelector('[role="dialog"]')!;
    expect(dialog.textContent).toContain('SMTP 密码');
    expect(document.body.textContent).not.toContain('saved-secret-fixture');
    await click('使用密码查看', dialog);
    expect(revealSettingValue).not.toHaveBeenCalled();

    const password = dialog.querySelector<HTMLInputElement>('input[autocomplete="current-password"]')!;
    await act(async () => {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')?.set?.call(password, 'current-password');
      password.dispatchEvent(new Event('input', { bubbles: true }));
    });
    await click('使用密码查看', dialog);
    expect(revealSettingValue).toHaveBeenCalledWith('mail.smtp.password', 'current-password', expect.any(AbortSignal));
    expect(document.querySelector('[role="dialog"]')?.textContent).toContain('saved-secret-fixture');
    expect(row.textContent).not.toContain('saved-secret-fixture');

    await click('关闭', document.querySelector('[role="dialog"]')!);
    expect(document.body.textContent).not.toContain('saved-secret-fixture');
    await click('查看', row);
    expect(document.querySelector('[role="dialog"] input[autocomplete="current-password"]')).not.toBeNull();
    await click('取消', document.querySelector('[role="dialog"]')!);
    expect(revealSettingValue).toHaveBeenCalledTimes(1);
  });

  it('reveals a secret using Passkey without a password', async () => {
    jest.mocked(supportsPasskeys).mockReturnValue(true);
    jest.mocked(passkeyStatus).mockResolvedValue({ enabled: true, loginAvailable: true });
    jest.mocked(revealSettingValue).mockResolvedValue({ value: 'passkey-secret-fixture' });

    await click('查看', container.querySelector('[data-setting="mail.smtp.password"]')!);
    const dialog = document.querySelector('[role="dialog"]')!;
    await act(async () => {
      dialog.querySelector<HTMLInputElement>('input[type="radio"][value="passkey"]')!.click();
    });
    expect(dialog.querySelector('input[autocomplete="current-password"]')).toBeNull();
    expect(revealSettingValue).not.toHaveBeenCalled();
    await click('使用Passkey查看', dialog);
    expect(revealSettingValue).toHaveBeenCalledWith('mail.smtp.password', undefined, expect.any(AbortSignal));
    expect(document.querySelector('[role="dialog"]')?.textContent).toContain('passkey-secret-fixture');
    await click('关闭', document.querySelector('[role="dialog"]')!);
    expect(document.body.textContent).not.toContain('passkey-secret-fixture');
  });
});
