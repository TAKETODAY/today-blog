alter table blogger add column auth_enabled boolean not null default true;

alter table t_api_key
    modify user_id bigint unsigned null,
    add column blogger_id int null,
    add constraint api_key_blogger_fk foreign key (blogger_id) references blogger (id) on delete cascade;

create table t_passkey_account
(
    blogger_id  int             not null primary key,
    user_handle binary(32)      not null unique,
    foreign key (blogger_id) references blogger (id) on delete cascade
) engine = InnoDB;

create table t_passkey
(
    id                bigint unsigned  not null auto_increment primary key,
    blogger_id        int              not null,
    credential_id     varbinary(1023)  not null unique,
    public_key_cose   blob             not null,
    name              varchar(80)      not null,
    signature_count   bigint unsigned  not null,
    backup_eligible   boolean          not null,
    backed_up         boolean          not null,
    created_at        datetime(6)      not null,
    last_used_at      datetime(6)      null,
    revoked_at        datetime(6)      null,
    foreign key (blogger_id) references t_passkey_account (blogger_id) on delete cascade
) engine = InnoDB default charset = utf8mb4;
