import React, { act } from 'react';
import { createRoot } from 'react-dom/client';
import Settings from '@/pages/system/settings';
import { queryGroups, querySettings, restoreDefaultSetting, revealSettingValue, updateSettings, updateSettingsWithSecrets } from '@/pages/system/settings/service';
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
  return ({ actionRef, columns, params, request, rowKey, toolBarRender }) => {
    const [rows, setRows] = useState([]);
    const reload = async () => {
      const { data } = await request(params);
      setRows(data);
    };
    useImperativeHandle(actionRef, () => ({ reload }));
    useEffect(() => {
      void reload();
    }, []);
    return <div>
      {toolBarRender()}
      {rows.map(row => <div key={row[rowKey]} data-setting={row[rowKey]}>
        {columns.map(column => <div key={column.key} data-column={column.key}>{column.render?.(null, row)}</div>)}
      </div>)}
    </div>;
  };
});
jest.mock('@/pages/system/settings/service', () => ({
  queryGroups: jest.fn(), querySettings: jest.fn(), restoreDefaultSetting: jest.fn(), revealSettingValue: jest.fn(),
  updateSettings: jest.fn(), updateSettingsWithSecrets: jest.fn(),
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
  let cdnValue: string | null;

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
    cdnValue = 'https://cdn.example.test';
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
      { id: 'site.icp', value: '备案号', valueType: 'string', allowNull: true },
      { id: 'site.cdn', value: cdnValue ?? undefined, valueType: 'string', allowNull: true },
      { id: 'site.links', value: '{}', valueType: 'map' },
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

  async function inputValue(input: HTMLInputElement | HTMLTextAreaElement, value: string) {
    await act(async () => {
      Object.getOwnPropertyDescriptor(Object.getPrototypeOf(input), 'value')?.set?.call(input, value);
      input.dispatchEvent(new Event('input', { bubbles: true }));
    });
  }

  it('submits an empty string when clearing the filing number and CDN address', async () => {
    jest.mocked(updateSettings).mockResolvedValueOnce(undefined);
    for (const id of ['site.icp', 'site.cdn']) {
      const row = container.querySelector(`[data-setting="${id}"]`)!;
      await click('编辑', row);
      await inputValue(row.querySelector<HTMLInputElement>('input')!, '');
    }

    await click('一键保存', container);

    expect(updateSettings).toHaveBeenCalledWith({ 'site.icp': '', 'site.cdn': '' });
  });

  it('saves and shows null separately from an empty string', async () => {
    jest.mocked(updateSettings).mockImplementation(async changes => {
      cdnValue = changes['site.cdn'];
    });
    const row = container.querySelector('[data-setting="site.cdn"]')!;
    const cell = row.querySelector('[data-column="value"]')!;
    const actions = row.querySelector('[data-column="action"]')!;

    await click('编辑', actions);
    expect(findButton('设为空', cell)).toBeUndefined();
    await click('设为空', actions);
    expect(cell.querySelector('input')?.placeholder).toBe('空');
    await click('一键保存', container);
    expect(updateSettings).toHaveBeenLastCalledWith({ 'site.cdn': null });
    expect(cell.textContent).toBe('空');

    await click('编辑', actions);
    expect(findButton('一键保存', container)?.disabled).toBe(true);
    expect(findButton('设为空字符串', cell)).toBeUndefined();
    await click('设为空字符串', actions);
    await click('一键保存', container);
    expect(updateSettings).toHaveBeenLastCalledWith({ 'site.cdn': '' });
    expect(cell.textContent).toBe('空字符串');
  });

  it.each([false, true])('shows the field error and keeps drafts after a rejected batch (with secret: %s)', async withSecret => {
    const text = '设置项 site.links 必须是有效的 JSON 对象。';
    const error = { response: { status: 400, data: {
      code: 'request.invalid', detail: text,
      errors: [{ field: 'site.links', code: 'setting.value.map', detail: text }],
    } } };
    const save = withSecret ? updateSettingsWithSecrets : updateSettings;
    jest.mocked(save).mockRejectedValueOnce(error);

    const links = container.querySelector('[data-setting="site.links"]')!;
    await click('编辑', links);
    const structuredInput = links.querySelector<HTMLTextAreaElement>('textarea')!;
    const duplicateKeys = '{"home":"原链接","home":"新链接"}';
    await inputValue(structuredInput, duplicateKeys);
    const cdn = container.querySelector('[data-setting="site.cdn"]')!;
    await click('编辑', cdn);
    const address = 'https://next.example.test';
    await inputValue(cdn.querySelector<HTMLInputElement>('input')!, address);

    if (withSecret) {
      const secret = container.querySelector('[data-setting="mail.smtp.password"]')!;
      await click('编辑', secret);
      await act(async () => {
        secret.querySelector('[role="combobox"]')!.dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
      });
      await act(async () => {
        document.querySelector('[title="清除值"]')!.dispatchEvent(new MouseEvent('click', { bubbles: true }));
      });
    }
    await click('一键保存', container);
    if (withSecret) {
      const dialog = document.querySelector('[role="dialog"]')!;
      await inputValue(dialog.querySelector<HTMLInputElement>('input[autocomplete="current-password"]')!, 'current-password');
      await click('使用密码保存', dialog);
      expect(document.querySelector('[role="dialog"]')).toBeNull();
      expect(updateSettingsWithSecrets).toHaveBeenCalledWith({
        changes: { 'site.links': duplicateKeys, 'site.cdn': address },
        secrets: { 'mail.smtp.password': { action: 'clear' } },
      }, 'current-password');
    }
    else {
      expect(updateSettings).toHaveBeenCalledWith({ 'site.links': duplicateKeys, 'site.cdn': address });
    }

    expect(showHttpErrorMessage).toHaveBeenCalledWith(error, '无法保存设置，请重试');
    expect(links.textContent).toContain(text);
    expect(structuredInput.value).toBe(duplicateKeys);
    expect(cdn.textContent).not.toContain(text);
    expect(cdn.querySelector('input')?.value).toBe(address);
    await inputValue(structuredInput, '{"home":"新链接"}');
    expect(links.textContent).not.toContain(text);
  });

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
    await inputValue(password, 'current-password');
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
