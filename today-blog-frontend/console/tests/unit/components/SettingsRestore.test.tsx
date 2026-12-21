import React, { act } from 'react';
import { createRoot } from 'react-dom/client';
import Settings from '@/pages/system/settings';
import { queryGroups, querySettings, restoreDefaultSetting } from '@/pages/system/settings/service';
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
  queryGroups: jest.fn(), querySettings: jest.fn(), restoreDefaultSetting: jest.fn(),
}));
jest.mock('@/services/passkeys', () => ({}));
jest.mock('@/utils/site-display', () => ({ applySiteSettings: jest.fn() }));
jest.mock('@/utils/error-handler', () => ({ showHttpErrorMessage: jest.fn() }));

describe('Restore a setting to its default', () => {
  const previous = globalThis.IS_REACT_ACT_ENVIRONMENT;
  const matchMedia = window.matchMedia;
  let container: HTMLDivElement;
  let root: import('react-dom/client').Root;
  let value: string;

  beforeEach(async () => {
    jest.clearAllMocks();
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
      { id: 'mail.smtp.password', valueType: 'string', secret: true, hasDefault: false },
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
    expect(restoreDefaultSetting).toHaveBeenCalledWith({ name: 'site.timezone', currentValue: 'Asia/Tokyo', defaultValue: 'Asia/Shanghai' });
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
});
