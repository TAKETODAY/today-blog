insert into t_option (name, value, `public`, description, value_type)
values ('site.policeFiling', '', true, '公安备案号（填写完整备案文案，留空则不显示）', 'string')
on duplicate key update name = name;
