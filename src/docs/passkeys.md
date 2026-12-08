# 博主 Passkey 登录与恢复

Passkey 直接绑定 `blogger.id`。公开博客和后台的密码登录统一使用 `POST /api/auth?v2`，只接受博主账号；密码和 Passkey 共用同一种博主会话。凭据表只保存公钥、随机用户句柄和使用记录；私钥留在设备、安全密钥或密码管理器中。博主 API Key 独立于浏览器会话认证。

## 启用

安装向导创建博主账号后，先到后台验证博主邮箱和密码。已有站点请先备份，升级启动时 Flyway 会执行 `v4.1__passkeys.sql`。在服务端 `application.yaml`（标准部署为 `/etc/today-blog/application.yaml`）中加入并重启：

```yaml
blog:
  auth:
    passkey:
      enabled: true
      rp-id: blog.example.com
      origins: https://blog.example.com
```

- 默认不启用 Passkey。正式环境使用 HTTPS；填浏览器看到的 Origin（协议、域名和非默认端口，无路径或尾部斜线），不要填写代理上游地址。多个 Origin 以逗号分隔。RP ID 不含协议、端口和路径，建议使用后台的完整域名。
- 测试站使用独立 RP ID 和数据库。RP ID 变更后旧凭据不能用于新域名；迁移时先确认密码可用，再用密码登录新站绑定新凭据。
- 本地开发可使用 `rp-id: localhost`，并将浏览器实际访问的地址加入 `origins`：公开博客开发服务为 `http://localhost:3000`，后台开发服务为 `http://localhost:8000`；直接访问内嵌前端时使用 `http://localhost:8080`。如浏览器未通过 HTTP 发送会话 Cookie，只在本地将 `server.session.cookie.secure` 设为 `false`。
- `server.session.cookie.path` 默认是 `/api`，确保登录后会话 Cookie 同时适用于 `/api/auth` 和 `/api/console`。如已有自定义配置，请保留这一覆盖范围。
- 反向代理保留浏览器 `Origin`，不要根据 `Host` 动态生成配置。认证接口按服务端看到的连接地址限流；共用代理的客户端共享配额。建议在代理层也按可信客户端地址限流。两步验证须到达同一个服务实例；服务重启后需重新开始操作。
- 服务端使用 `webauthn4j-core`，沿用已有凭据的 COSE 公钥和用户句柄。浏览器端使用标准 WebAuthn，建议使用当前版本的 Chrome、Edge、Safari 或 Firefox。指纹、人脸、设备 PIN、支持可发现凭据的 FIDO2 安全密钥，以及手机扫码跨设备认证，取决于浏览器、系统和验证器的支持情况。跨设备认证通常要求两台设备启用蓝牙。旧浏览器可继续使用密码。

## 添加、撤销和恢复

用密码登录后台，在 **系统 → 账号设置 → Passkey** 添加凭据。建议分别绑定主用设备和独立备用设备或安全密钥。添加时重新输入博主密码，注册请求在两分钟内有效且只能使用一次。之后可在公开博客的 `/login` 或后台登录页点击「使用 Passkey 登录」，无需输入邮箱。

撤销和删除时也必须验证当前密码，保证仍有可用的密码恢复入口。撤销立即阻止该凭据的新登录，已建立的会话继续有效直至退出或过期。删除只移除服务端的已撤销记录；还需在设备或密码管理器里移除对应凭据。

设备丢失或同步服务不可用时，使用备用 Passkey 或博主密码登录，撤销丢失的凭据，再绑定替代设备。如果全部凭据和密码均不可用，由有数据库和服务运维权限的管理员先停服务、备份数据库，再为确认过的 `blogger.id` 通过受控数据库连接写入新生成的 bcrypt 密码散列（与 `blogger.passwd` 现有格式相同）。不要把明文密码写入 SQL、日志或命令历史。怀疑账号失陷时同时撤销该博主的相关 Passkey 和 API Key、清除持久会话后再恢复服务。没有匿名重置入口。

升级前，请将客户端使用的旧普通用户 API Key 更换为后台创建的博主 API Key。升级后，只接受绑定 `blogger.id` 的 API Key；旧 Key 会失效，且不会按邮箱自动转移。升级保留普通用户表及历史评论，评论显示使用原来保存的昵称、邮箱和网址。评论邮件统一由后端 `comment.send.mail` 配置控制。

## 本地浏览器验证

在启用 Passkey 的临时站点上使用简体中文界面。从 `today-blog-frontend/console` 运行以下命令；通过环境变量提供测试站点的博主邮箱和密码：

```sh
PASSKEY_TEST_URL=http://localhost:8080/blog-admin/ node tests/passkeys-browser.cjs
```

脚本使用 `PASSKEY_TEST_EMAIL`、`PASSKEY_TEST_PASSWORD`，通过 Chrome 虚拟验证器测试两个独立凭据的绑定、免密登录、拒绝重放、撤销和密码回退。站点须允许上述本地 Origin，运行机须安装 Chrome 或 Chromium。
