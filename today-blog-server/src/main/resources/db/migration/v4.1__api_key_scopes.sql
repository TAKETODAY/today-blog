alter table t_api_key
    add column scopes varchar(255) not null default '';
