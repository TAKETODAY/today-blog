const BASE_URL = process.env.E2E_BASE_URL || 'http://localhost:8000';
const bloggerSession = { name: 'E2E Blogger', email: 'blogger@example.test', avatar: null, introduce: null };
const SECRET_SETTINGS = '/api/console/settings/secret';
let authenticated;
let passkeyAvailable;
let pageErrors;
let unexpectedApi;
let dashboardArticles;
let visitGeography;
let settingUpdates;

beforeEach(async () => {
  authenticated = true;
  passkeyAvailable = false;
  pageErrors = [];
  unexpectedApi = [];
  dashboardArticles = [];
  visitGeography = { locations: [], unknownPv: 0 };
  settingUpdates = [];
  await page.setViewport({ width: 1440, height: 1000 });
  await page.setRequestInterception(true);
  page.removeAllListeners('request');
  page.removeAllListeners('pageerror');
  page.on('pageerror', error => pageErrors.push(error.message));
  page.on('request', request => {
    const url = new URL(request.url());
    if (url.pathname.startsWith('/api/')) {
      let data;
      if (url.pathname === '/api/settings') {
        data = { 'site.copyright': 'E2E Copyright' };
      }
      else if (url.pathname === '/api/auth/passkeys/status') {
        data = { enabled: passkeyAvailable, loginAvailable: passkeyAvailable };
      }
      else if (url.pathname === '/api/auth/passkeys/settings' && request.method() === 'GET') {
        data = { enabled: false, rpId: '', origins: '' };
      }
      else if (url.pathname === '/api/console/sessions' && request.method() === 'GET') {
        data = [];
      }
      else if (url.pathname === '/api/auth') {
        if (request.method() === 'POST' && url.searchParams.has('v2')) {
          authenticated = true;
        }
        if (!authenticated) {
          return request.respond({ status: 204 });
        }
        data = bloggerSession;
      }
      else if (url.pathname === '/api/console/statistics/dashboard') {
        data = { articles: dashboardArticles, articleCount: dashboardArticles.length, logs: [], comments: [] };
      }
      else if (url.pathname === '/api/console/statistics/visit-geography') {
        data = visitGeography;
      }
      else if (url.pathname === '/api/console/articles') {
        data = { data: [], current: 1, size: 10, total: 0 };
      }
      else if (url.pathname === '/api/console/settings/groups') {
        data = [{ id: 'site', count: 2 }, { id: 'comment', count: 1 }, { id: 'mail', count: 2 }];
      }
      else if (request.method() === 'POST' && url.pathname === `${SECRET_SETTINGS}/options` && passkeyAvailable) {
        data = { publicKey: { challenge: 'AQ' } };
      }
      else if (request.method() === 'PUT' && ['/api/console/settings', '/api/console/settings/batch', SECRET_SETTINGS].includes(url.pathname)) {
        const body = JSON.parse(request.postData());
        settingUpdates.push({ path: url.pathname, body });
        if (url.pathname === SECRET_SETTINGS && body.assertion) {
          return request.respond({
            status: 401, contentType: 'application/problem+json',
            body: JSON.stringify({ status: 401, code: 'auth.invalid_credentials' }),
          });
        }
        return request.respond({ status: 204 });
      }
      else if (url.pathname === '/api/console/settings') {
        const group = url.searchParams.get('group');
        data = [
          { id: 'site.copyright', value: 'E2E Copyright', valueType: 'string', open: true },
          { id: 'site.name', value: 'E2E Site', valueType: 'string', open: true },
          { id: 'comment.check', value: 'true', valueType: 'bool', open: true },
          { id: 'mail.smtp.host', value: '', valueType: 'string', open: false },
          { id: 'mail.smtp.password', secret: true, configured: true, valueType: 'string', open: false },
        ].filter(setting => !group || setting.id.startsWith(`${group}.`));
      }
      else if (url.pathname === '/api/console/categories') {
        data = [];
      }
      else if (['/api/console/statistics/pv', '/api/console/statistics/os', '/api/console/statistics/browser'].includes(url.pathname)) {
        data = {};
      }
      else {
        unexpectedApi.push(`${request.method()} ${url.pathname}`);
        return request.respond({ status: 500, contentType: 'application/json', body: '{}' });
      }
      return request.respond({ status: 200, contentType: 'application/json', body: JSON.stringify(data) });
    }
    // 不访问外部 CDN、字典或真实后端。
    if (url.origin !== new URL(BASE_URL).origin) return request.abort();
    return request.continue();
  });
  await page.goto(`${BASE_URL}/#/user/login`);
  await page.waitForSelector('input');
  await page.evaluate(() => { localStorage.clear(); sessionStorage.clear(); });
});

afterEach(() => {
  expect(pageErrors).toEqual([]);
  expect(unexpectedApi).toEqual([]);
});

async function open(route) {
  await page.goto('about:blank');
  await page.goto(`${BASE_URL}/#${route}`);
}

test('system settings renders its table without the React defaultProps warning', async () => {
  const warnings = [];
  const collectWarnings = message => {
    const text = message.text();
    if (text.includes('Support for defaultProps') && /^\s+at Table \(/m.test(text)) {
      warnings.push(text.split('\n')[0]);
    }
  };
  page.on('console', collectWarnings);
  try {
    await open('/system/settings');
    await page.waitForFunction(() => document.querySelector('.ant-table-tbody')?.textContent.includes('site.copyright'));
    expect(warnings).toEqual([]);
  }
  finally {
    page.off('console', collectWarnings);
  }
});

async function clickSettingAction(name, label) {
  const button = await page.waitForXPath(`//tr[@data-row-key="${name}"]//button[translate(normalize-space(.), " ", "")="${label}"]`);
  await button.click();
}

async function changeSettingText(name, value) {
  const input = `tr[data-row-key="${name}"] input`;
  await page.click(input, { clickCount: 3 });
  await page.type(input, value);
}

async function saveAllSettings() {
  const button = await page.waitForXPath('//button[normalize-space(.)="一键保存" and not(@disabled)]', { visible: true });
  await button.click();
}

test('edits multiple rows and saves changes across groups in one request', async () => {
  await open('/system/settings');
  await clickSettingAction('site.copyright', '编辑');
  await clickSettingAction('site.name', '编辑');

  const input = 'tr[data-row-key="site.copyright"] input';
  expect(await page.$eval(input, element => element.value)).toBe('E2E Copyright');
  expect(settingUpdates).toEqual([]);
  await changeSettingText('site.copyright', 'Updated copyright');
  await changeSettingText('site.name', 'Discarded site name');
  await clickSettingAction('site.name', '取消');

  const comment = await page.waitForXPath('//*[@role="tab"][contains(normalize-space(.), "评论")]');
  await comment.click();
  const toggle = await page.waitForSelector('tr[data-row-key="comment.check"] button[role="switch"]');
  await toggle.click();
  expect(settingUpdates).toEqual([]);

  await saveAllSettings();
  await page.waitForXPath('//tr[@data-row-key="comment.check"]//button[normalize-space(.)="编辑"]');
  expect(settingUpdates).toEqual([{
    path: '/api/console/settings/batch',
    body: { 'site.copyright': 'Updated copyright', 'comment.check': 'false' },
  }]);
});

test.each([
  ['password', false],
  ['password after a failed Passkey attempt', true],
])('submits ordinary and sensitive changes together using %s', async (_method, tryPasskey) => {
  const confirmationValue = 'fixture confirmation value';
  passkeyAvailable = tryPasskey;
  await open('/system/settings?group=mail');
  if (tryPasskey) {
    await page.evaluate(() => {
      navigator.credentials.get = async () => {
        const buffer = new Uint8Array([1]).buffer;
        return {
          id: 'AQ', type: 'public-key', getClientExtensionResults: () => ({}),
          response: { clientDataJSON: buffer, authenticatorData: buffer, signature: buffer, userHandle: null },
        };
      };
    });
  }
  await clickSettingAction('mail.smtp.host', '编辑');
  await changeSettingText('mail.smtp.host', 'smtp.example.test');
  await clickSettingAction('mail.smtp.password', '编辑');
  const action = 'tr[data-row-key="mail.smtp.password"] input[role="combobox"]';
  await page.focus(action);
  await page.keyboard.press('ArrowDown');
  await page.waitForSelector(`${action}[aria-expanded="true"]`);
  await page.keyboard.press('ArrowDown');
  await page.keyboard.press('Enter');
  await page.waitForSelector('input[autocomplete="new-password"]', { visible: true });
  await page.type('input[autocomplete="new-password"]', 'smtp-test-value');

  await saveAllSettings();
  const dialog = '[role="dialog"]';
  const confirmation = `${dialog} input[autocomplete="current-password"]`;
  const confirm = `${dialog} .ant-modal-footer .ant-btn-primary`;
  await page.waitForSelector(confirmation, { visible: true });
  await page.waitForFunction(selector => {
    const modal = document.querySelector(selector);
    return modal && modal.getAnimations({ subtree: true }).length === 0;
  }, {}, dialog);
  expect(settingUpdates).toEqual([]);
  const batch = {
    changes: { 'mail.smtp.host': 'smtp.example.test' },
    secrets: { 'mail.smtp.password': { action: 'replace', value: 'smtp-test-value' } },
  };
  if (tryPasskey) {
    const passkey = await page.waitForXPath('//*[@role="radiogroup"]//label[normalize-space(.)="Passkey"]');
    await passkey.click();
    await page.waitForSelector(confirmation, { hidden: true });
    await page.click(confirm);
    await page.waitForFunction(() => document.body.textContent.includes('Passkey 验证未通过，请重试或改用当前密码。'));
    expect(settingUpdates).toEqual([{ path: SECRET_SETTINGS, body: { batch, assertion: expect.any(String) } }]);

    const password = await page.waitForXPath('//*[@role="radiogroup"]//label[normalize-space(.)="密码"]');
    await password.click();
    await page.waitForSelector(confirmation, { visible: true });
  }
  await page.type(confirmation, confirmationValue);
  await page.click(confirm);
  await page.waitForSelector(dialog, { hidden: true });
  expect(settingUpdates).toHaveLength(tryPasskey ? 2 : 1);
  expect(settingUpdates.at(-1)).toEqual({ path: SECRET_SETTINGS, body: { batch, password: confirmationValue } });
});

test('article list renders and changes table density without deprecated React and Ant Design APIs', async () => {
  const warnings = [];
  const collectWarnings = message => {
    if (/Support for defaultProps|Dropdown.*`overlay` is deprecated|findDOMNode is deprecated/.test(message.text())) {
      warnings.push(message.text());
    }
  };
  page.on('console', collectWarnings);
  try {
    await open('/blog/articles');
    await page.waitForSelector('.ant-pro-sider');
    await page.waitForSelector('.ant-pro-table-search form');
    await page.waitForSelector('.ant-pro-table .ant-table');
    const densityToggle = '.ant-pro-table span[aria-label="column-height"]';
    await page.waitForSelector(densityToggle, { visible: true });
    await page.$eval(densityToggle, element => element.click());
    const compactOption = '.ant-dropdown-menu-item[data-menu-id$="-small"]';
    await page.waitForSelector(compactOption, { visible: true });
    await page.$eval(compactOption, element => element.click());
    await page.waitForSelector('.ant-pro-table .ant-table-small');
    expect(warnings).toEqual([]);
  }
  finally {
    page.removeListener('console', collectWarnings);
  }
});

test.each([1440, 390])('latest article cards contain long text and keep their footers aligned at %ipx', async width => {
  const longText = 'LongUnbrokenArticleText'.repeat(20);
  dashboardArticles = [longText, '简短摘要', null].map((summary, index) => ({
    id: index + 1,
    uri: `layout-check-${index}`,
    title: index === 0 ? longText : `文章 ${index + 1}`,
    summary,
    updateAt: '2026-11-20T12:00:00Z',
  }));
  await page.setViewport({ width, height: 1000 });
  await open('/workplace');
  await page.waitForFunction(() => document.querySelectorAll('.ant-card-grid').length === 3);

  const cards = await page.$$eval('.ant-card-grid', tiles => tiles.map(tile => {
    const [title, view] = tile.querySelectorAll('a');
    const bounds = tile.getBoundingClientRect();
    const titleBounds = title.getBoundingClientRect();
    const footer = view.parentElement.getBoundingClientRect();
    return {
      titleFits: titleBounds.right <= bounds.right,
      hasNoHorizontalOverflow: tile.scrollWidth <= tile.clientWidth,
      footerOffset: footer.top - bounds.top,
      footerBelowTitle: footer.top >= titleBounds.bottom,
    };
  }));
  for (const card of cards) {
    expect(card.titleFits).toBe(true);
    expect(card.hasNoHorizontalOverflow).toBe(true);
    expect(card.footerBelowTitle).toBe(true);
    expect(card.footerOffset).toBeCloseTo(cards[0].footerOffset, 0);
  }
});

test.each([1440, 390])('visit map shows country totals and drills into cities at %ipx', async width => {
  visitGeography = {
    locations: [
      { country: '中国', province: '浙江省', city: '杭州市', pv: 80 },
      { country: 'China', province: '广东省', city: '深圳市', pv: 40 },
      { country: '美国', province: 'California', city: null, pv: 24 },
    ],
    unknownPv: 3,
  };
  await page.setViewport({ width, height: 1000 });
  await open('/workplace');
  const map = 'section[aria-label="访问地图"]';
  await page.waitForSelector('.ant-pro-drawer-sider .ant-drawer-mask', { hidden: true });
  await page.waitForSelector(`${map} canvas`, { visible: true });
  const china = await page.waitForXPath(`//section[@aria-label="访问地图"]//button[normalize-space(.)="中国"]`);
  expect(await page.$eval(map, section => section.scrollWidth <= section.clientWidth)).toBe(true);
  expect(await page.$eval(map, section => section.textContent)).toContain('中国120');
  await china.evaluate(button => button.scrollIntoView({ block: 'center' }));
  await page.waitForFunction(button => {
    const { left, top, width: buttonWidth, height } = button.getBoundingClientRect();
    return button.contains(document.elementFromPoint(left + buttonWidth / 2, top + height / 2));
  }, { timeout: 5000 }, china);
  await china.click();
  await page.waitForFunction(selector => document.querySelector(selector)?.textContent.includes('杭州市80'),
    { timeout: 5000 }, map);
  expect(await page.$eval(map, section => section.textContent)).toContain('无法定位：3 PV');
});

test('login stays outside the admin layout', async () => {
  await open('/user/login');
  await page.waitForSelector('input');
  expect(await page.$('[aria-label="界面设置"]')).toBeNull();
  expect(await page.$('.ant-pro-sider')).toBeNull();
});

test('password login opens the requested editor with a session that has no ID', async () => {
  authenticated = false;
  await open('/user/login?redirect=%2Farticles%2Fwrite');
  await page.waitForSelector('#email', { visible: true, timeout: 5000 });
  await page.click('#email', { clickCount: 3 });
  await page.type('#email', bloggerSession.email);
  await page.type('#password', 'test password');
  const [login] = await Promise.all([
    page.waitForResponse(response => response.url().endsWith('/api/auth?v2') && response.request().method() === 'POST', { timeout: 5000 }),
    page.keyboard.press('Enter'),
  ]);
  expect(login.status()).toBe(200);
  expect(await login.json()).toEqual(bloggerSession);
  await page.waitForFunction(() => location.hash.startsWith('#/articles/write'), { timeout: 5000 });
  await page.waitForSelector('.CodeMirror');
  await page.reload();
  await page.waitForSelector('.CodeMirror');
});

test('anonymous users cannot open the article editor', async () => {
  authenticated = false;
  await open('/articles/write');
  await page.waitForSelector('.ant-result-403');
  expect(await page.$('.CodeMirror')).toBeNull();
});

test('authenticated users can load and type in the Markdown editor', async () => {
  await open('/articles/write');
  await page.waitForSelector('.CodeMirror');
  expect(await page.$('.editor-toolbar button.bold svg')).not.toBeNull();
  const value = await page.evaluate(() => {
    const editor = document.querySelector('.CodeMirror').CodeMirror;
    editor.setValue('# E2E Markdown');
    return editor.getValue();
  });
  expect(value).toBe('# E2E Markdown');
  await page.reload();
  await page.waitForSelector('.article-editor-save-status.is-saved');
  await page.waitForSelector('.CodeMirror');
  expect(await page.$eval('.CodeMirror', element => element.CodeMirror.getValue())).toBe('# E2E Markdown');
});

test.each([390, 720])('local drafts can be resumed without horizontal overflow at %ipx', async width => {
  await page.setViewport({ width, height: 844 });
  await open('/articles/write');
  await page.waitForSelector('.article-editor-drafts-button');
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  await page.evaluate(() => {
    localStorage.setItem('today-blog:article-drafts:site:narrow', JSON.stringify({
      version: 1, id: 'narrow', mode: 'markdown', savedAt: Date.now(),
      post: { title: 'LongDraftTitle'.repeat(5), markdown: '# Saved draft' },
    }));
  });
  await page.click('.article-editor-drafts-button');
  const row = '[data-draft-id="narrow"]';
  await page.waitForSelector(row, { visible: true });
  await page.waitForFunction(() => {
    const modal = document.querySelector('.draft-dialog');
    return modal && getComputedStyle(modal).opacity === '1' && getComputedStyle(modal).transform === 'none';
  });
  expect(await page.$eval('.draft-dialog .ant-modal-content', modal => modal.scrollWidth <= modal.clientWidth)).toBe(true);
  await page.click(`${row} .draft-list-resume`);
  await page.waitForFunction(() => document.querySelector('.CodeMirror')?.CodeMirror.getValue() === '# Saved draft');
});

test('the Markdown editor scroll area fills the side-by-side preview height', async () => {
  await open('/articles/write');
  await page.waitForSelector('.CodeMirror');
  await page.evaluate(() => {
    const editor = document.querySelector('.CodeMirror').CodeMirror;
    editor.setValue('# E2E Markdown\n\n' + 'A long article paragraph.\n\n'.repeat(80));
  });
  await page.click('.editor-toolbar .side-by-side');
  await page.waitForSelector('.editor-preview-active-side h1', { visible: true });

  for (const height of [1000, 800, 300]) {
    await page.setViewport({ width: 1440, height });
    const bounds = await page.evaluate(() => {
      const editor = document.querySelector('.CodeMirror-fullscreen').getBoundingClientRect();
      const scroller = document.querySelector('.CodeMirror-scroll');
      const preview = document.querySelector('.editor-preview-active-side').getBoundingClientRect();
      // CodeMirror adds padding below the visible scroll area to conceal the native scrollbar.
      const scrollerBottom = scroller.getBoundingClientRect().bottom - parseFloat(getComputedStyle(scroller).paddingBottom);
      return { editorTop: editor.top, scrollerBottom, previewTop: preview.top, previewBottom: preview.bottom };
    });
    expect(bounds.editorTop).toBe(bounds.previewTop);
    expect(bounds.previewBottom).toBe(height);
    expect(bounds.scrollerBottom).toBe(bounds.previewBottom);
  }

  await page.click('.editor-toolbar button.fullscreen');
  expect(await page.$('.editor-preview-active-side')).toBeNull();
  expect(await page.$eval('.CodeMirror-scroll', scroller => getComputedStyle(scroller).maxHeight)).toBe('600px');
});

test.each(['side', 'top', 'mix'])('settings remains available with %s navigation after reload', async layout => {
  await open('/system/account');
  await page.waitForSelector('[aria-label="界面设置"]', { visible: true, timeout: 5000 });
  await page.click('[aria-label="界面设置"]');
  await page.waitForSelector('.ant-drawer-open', { timeout: 5000 });
  await page.waitForFunction(value => {
    const element = document.querySelector(`.ant-pro-setting-drawer-block-checkbox-item-${value}`);
    if (!element) {
      return false;
    }
    const rect = element.getBoundingClientRect();
    return rect.width > 0 && rect.height > 0
      && element.contains(document.elementFromPoint(rect.x + rect.width / 2, rect.y + rect.height / 2));
  }, { timeout: 5000 }, layout);
  await page.click(`.ant-pro-setting-drawer-block-checkbox-item-${layout}`);
  await page.waitForFunction(value => {
    return JSON.parse(localStorage.getItem('today-blog-console-layout') || '{}').layout === value;
  }, { timeout: 5000 }, layout);
  await page.reload();
  await page.waitForSelector('[aria-label="界面设置"]');
  expect(await page.evaluate(() => JSON.parse(localStorage.getItem('today-blog-console-layout')).layout)).toBe(layout);
});
