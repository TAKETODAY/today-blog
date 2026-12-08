alter table blogger add column passkey_user_handle binary(32) null unique;

update blogger b
    join t_passkey_account a on a.blogger_id = b.id
    set b.passkey_user_handle = a.user_handle;

alter table t_passkey
    drop foreign key t_passkey_ibfk_1,
    add constraint passkey_blogger_fk foreign key (blogger_id) references blogger (id) on delete cascade;

drop table t_passkey_account;

alter table blogger drop column auth_enabled;
