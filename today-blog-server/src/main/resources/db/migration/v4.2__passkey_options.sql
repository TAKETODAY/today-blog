insert into t_option (name, value, `public`, description, value_type)
values ('auth.passkey.enabled', 'false', false, '启用 Passkey 登录（在账号设置中编辑）', 'bool'),
       ('auth.passkey.relyingPartyId', '', false, 'Passkey RP ID（在账号设置中编辑）', 'string'),
       ('auth.passkey.origins', '', false, 'Passkey 允许的来源（在账号设置中编辑）', 'string'),
       ('auth.passkey.revision', '', false, 'Passkey 配置修订号（系统维护）', 'string');
