-- 检查截至此迁移版本由 settings.json 声明为公开的键，防止旧库的私有值意外公开。
-- 私有记录命中时，在删除任何列之前以重复主键报错。
create temporary table t_review_settings_before_making_public
(
    name varchar(255) not null primary key
);

insert into t_review_settings_before_making_public (name)
values ('legacy_private_setting_would_be_public');

insert into t_review_settings_before_making_public (name)
select 'legacy_private_setting_would_be_public'
from t_setting
where `public` = 0 and lower(name) in (
    'article.feed.list.size',
    'comment.check', 'comment.content.length', 'comment.list.size', 'comment.placeholder', 'comment.send.mail',
    'mail.enable',
    'site.cdn', 'site.copyright', 'site.description', 'site.host', 'site.icp', 'site.keywords',
    'site.list.size', 'site.locale', 'site.max.list.size', 'site.name', 'site.otherfooter',
    'site.policefiling', 'site.subtitle', 'site.timezone', 'site.version'
);

drop temporary table t_review_settings_before_making_public;

alter table t_setting
    drop column `public`,
    drop column description,
    drop column value_type,
    drop column update_at;
