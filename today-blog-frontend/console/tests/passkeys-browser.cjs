const assert = require('node:assert/strict');
const getBrowser = require('./getBrowser');

const base = process.env.PASSKEY_TEST_URL;
const email = process.env.PASSKEY_TEST_EMAIL;
const password = process.env.PASSKEY_TEST_PASSWORD;

async function clickText(page, selector, text) {
  const result = await page.waitForFunction((query, label) => {
    return [...document.querySelectorAll(query)].find(node => {
      if (node.disabled || !node.getClientRects().length || node.textContent.replace(/\s/g, '') !== label) {
        return false;
      }
      const bounds = node.getBoundingClientRect();
      return node.contains(document.elementFromPoint(bounds.x + bounds.width / 2, bounds.y + bounds.height / 2));
    });
  }, {}, selector, text.replace(/\s/g, ''));
  await result.asElement().click();
  await result.dispose();
}

async function request(page, path, method = 'GET', body) {
  return page.evaluate(async (url, verb, payload) => {
    const response = await fetch(url, {
      method: verb,
      cache: 'no-store',
      headers: payload ? { 'Content-Type': 'application/json' } : undefined,
      body: payload ? JSON.stringify(payload) : undefined,
    });
    return { status: response.status, data: await response.json().catch(() => null) };
  }, path, method, body);
}

async function run() {
  if (!base || !email || !password || new URL(base).hostname !== 'localhost') {
    throw new Error('Set PASSKEY_TEST_URL (localhost console URL), PASSKEY_TEST_EMAIL and PASSKEY_TEST_PASSWORD for a disposable test site.');
  }
  const browser = await getBrowser();
  try {
    const page = await browser.newPage();
    if (process.env.PASSKEY_TEST_TRACE === '1') {
      page.on('response', response => {
        const path = new URL(response.url()).pathname;
        if (path.startsWith('/api/auth')) {
          console.log(response.request().method(), path, response.status());
        }
      });
    }
    const cdp = await page.target().createCDPSession();
    await cdp.send('WebAuthn.enable');
    const addAuthenticator = async () => (await cdp.send('WebAuthn.addVirtualAuthenticator', {
      options: {
        protocol: 'ctap2', transport: 'usb', hasResidentKey: true,
        hasUserVerification: true, isUserVerified: true, automaticPresenceSimulation: true,
      },
    })).authenticatorId;

    // 完成首次密码登录并打开账号设置。
    await page.goto(`${base}#/user/login?redirect=%2Fsystem%2Faccount`);
    const signInWithPassword = async () => {
      await page.waitForSelector('#email');
      await page.click('#email', { clickCount: 3 });
      await page.type('#email', email);
      await page.type('#password', password);
      const [response] = await Promise.all([
        page.waitForResponse(response => response.url().endsWith('/api/auth?v2') && response.request().method() === 'POST'),
        page.keyboard.press('Enter'),
      ]);
      assert.equal(response.status(), 200);
      await page.waitForFunction(() => !location.hash.startsWith('#/user/login'));
    };
    await signInWithPassword();

    await clickText(page, 'button', '配置 Passkey');
    await page.waitForSelector('.ant-modal input[maxlength="253"]', { visible: true });
    const toggle = '.ant-modal button[role="switch"]';
    if (await page.$eval(toggle, button => button.getAttribute('aria-checked') === 'false')) {
      await page.click(toggle);
    }
    const fill = async (selector, value) => {
      await page.click(selector, { clickCount: 3 });
      await page.type(selector, value);
    };
    await fill('.ant-modal input[maxlength="253"]', 'localhost');
    await fill('.ant-modal textarea', new URL(base).origin);
    const actionPassword = '#passkey-action_password';
    await page.type(actionPassword, password);
    const [saved] = await Promise.all([
      page.waitForResponse(response => response.url().endsWith('/api/auth/passkeys/settings')
        && response.request().method() === 'PUT'),
      page.keyboard.press('Enter'),
    ]);
    assert.equal(saved.status(), 200, await saved.text());
    await page.waitForSelector('.ant-modal-wrap', { hidden: true });

    const enroll = async name => {
      await page.reload();
      await clickText(page, 'button', '添加 Passkey');
      await page.waitForSelector('.ant-modal input[maxlength="80"]', { visible: true });
      await page.type('.ant-modal input[maxlength="80"]', name);
      await page.type(actionPassword, password);
      const options = page.waitForResponse(response => response.url().endsWith('/api/auth/passkeys/registration/options'));
      const done = page.waitForResponse(response => response.url().endsWith('/api/auth/passkeys/registration'));
      done.catch(() => {});
      await page.keyboard.press('Enter');
      const optionsResponse = await options;
      assert.equal(optionsResponse.status(), 200, await optionsResponse.text());
      const response = await done.catch(error => {
        throw new Error(`Registration did not finish for ${name}`, { cause: error });
      });
      assert.equal(response.status(), 204, await response.text());
      await page.waitForFunction(label => [...document.querySelectorAll('.ant-list-item-meta-title')]
        .some(title => title.textContent.includes(label)), {}, name);
      await page.waitForSelector('.ant-modal-wrap', { hidden: true });
    };

    const runId = Date.now();
    const primaryName = `Virtual primary key ${runId}`;
    const spareName = `Virtual spare key ${runId}`;
    const first = await addAuthenticator();
    await enroll(primaryName);
    const primary = await cdp.send('WebAuthn.getCredentials', { authenticatorId: first });
    assert.equal(primary.credentials.length, 1);
    await cdp.send('WebAuthn.removeVirtualAuthenticator', { authenticatorId: first });
    await addAuthenticator();
    await enroll(spareName);

    const list = '/api/auth/passkeys';
    const credentials = await request(page, list);
    assert.equal(credentials.status, 200);
    const spare = credentials.data.find(item => item.name === spareName);
    const enrolledPrimary = credentials.data.find(item => item.name === primaryName);
    assert.ok(spare);
    assert.ok(enrolledPrimary);
    const logout = async () => {
      assert.equal((await request(page, '/api/auth', 'DELETE')).status, 200);
      await page.goto('about:blank');
      await page.goto(`${base}#/user/login?redirect=%2Fsystem%2Faccount`);
    };
    const signInWithPasskey = async () => {
      const done = page.waitForResponse(response => response.url().endsWith('/api/auth/passkeys/login'));
      await clickText(page, 'button', '使用 Passkey 登录');
      return done;
    };

    await logout();
    const login = await signInWithPasskey();
    assert.equal(login.status(), 200);
    const assertion = JSON.parse(login.request().postData());
    await page.waitForFunction(() => !location.hash.startsWith('#/user/login'));
    assert.equal((await request(page, '/api/auth')).status, 200);
    await page.reload();
    await page.waitForFunction(() => Array.from(document.querySelectorAll('button'))
      .some(button => button.textContent.includes('添加 Passkey')));
    assert.ok((await request(page, list)).data.find(item => item.id === spare.id).lastUsedAt);
    assert.equal((await request(page, `${list}/login`, 'POST', assertion)).status, 401);
    assert.equal((await request(page, `${list}/login/options`, 'POST')).status, 200);
    assert.equal((await request(page, `${list}/login`, 'POST', assertion)).status, 401);

    assert.equal((await request(page, `${list}/${spare.id}/revoke`, 'POST', { password })).status, 204);
    const remaining = await request(page, `${list}/login/options`, 'POST');
    assert.equal(remaining.status, 200);
    assert.equal(remaining.data.publicKey.allowCredentials.length, 1);
    const primaryId = Buffer.from(primary.credentials[0].credentialId, 'base64').toString('base64url');
    assert.equal(remaining.data.publicKey.allowCredentials[0].id, primaryId);
    assert.equal((await request(page, `${list}/${enrolledPrimary.id}/revoke`, 'POST', { password })).status, 204);
    assert.equal((await request(page, `${list}/login/options`, 'POST')).status, 204);
    const [statusResponse] = await Promise.all([
      page.waitForResponse(response => response.url().endsWith(`${list}/status`)),
      logout(),
    ]);
    assert.equal((await statusResponse.json()).loginAvailable, false);
    await page.waitForSelector('#password');
    assert.ok(!await page.$$eval('button', buttons => buttons.some(button => button.textContent.includes('使用 Passkey 登录'))));
    assert.ok(!await page.$eval('body', body => body.textContent.includes('没有可用的 Passkey')));

    // 撤销不影响密码回退；仅允许删除已撤销的记录。
    await signInWithPassword();
    assert.equal((await request(page, `${list}/${spare.id}/delete`, 'POST', { password })).status, 204);
    assert.equal((await request(page, `${list}/${enrolledPrimary.id}/delete`, 'POST', { password })).status, 204);
    console.log('Passkey browser flow passed');
  }
  finally {
    await browser.close();
  }
}

run().catch(error => {
  console.error(error);
  process.exitCode = 1;
});
