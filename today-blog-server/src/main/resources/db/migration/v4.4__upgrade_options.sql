-- 保留旧表，供旧版本程序回滚时读取。
insert into t_option (name, value, `public`, description, value_type)
select concat('maintenance.upgrade.', settings.name),
       case settings.name
           when 'backupEnabled' then if(coalesce(legacy.backup_enabled, true), 'true', 'false')
           when 'backupTimeoutSeconds' then cast(coalesce(legacy.backup_timeout_seconds, 600) as char)
           when 'healthTimeoutSeconds' then cast(coalesce(legacy.health_timeout_seconds, 90) as char)
           when 'note' then coalesce(legacy.note, '')
       end,
       false, settings.description, settings.value_type
from (select 'backupEnabled' as name, '升级前默认执行数据库备份' as description, 'bool' as value_type
      union all select 'backupTimeoutSeconds', '升级备份超时（秒）', 'number'
      union all select 'healthTimeoutSeconds', '升级后健康检查超时（秒）', 'number'
      union all select 'note', '默认升级备注', 'string') settings
left join t_upgrade_setting legacy on legacy.id = 1;
