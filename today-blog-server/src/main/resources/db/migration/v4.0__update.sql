create table t_backup
(
    id                  bigint unsigned not null auto_increment primary key,
    name                varchar(200)    not null,
    status              varchar(32)     not null,
    version             varchar(100)    null,
    build               varchar(32)     null,
    created_at          datetime        not null,
    protected_backup    boolean         not null default false,
    manifest_sha256     char(64)        null,
    total_bytes         bigint          not null default 0,
    source_operation_id bigint unsigned null,
    location            varchar(1024)   null,
    scope               varchar(500)    null,
    restore_verified_at datetime        null
);

create table t_upgrade_package
(
    id            bigint unsigned not null auto_increment primary key,
    original_name varchar(255)    not null,
    display_name  varchar(255)    null,
    note          varchar(500)    null,
    status        varchar(32)     not null,
    version       varchar(100)    not null,
    build         bigint          not null,
    file_size     bigint          not null,
    sha256        char(64)        not null,
    entry_count   int             not null default 0,
    location      varchar(1024)   not null,
    created_at    datetime        not null,
    consumed_at   datetime        null
);

create table t_upgrade_record
(
    id                           bigint unsigned not null auto_increment primary key,
    package_id                   bigint unsigned not null,
    package_name                 varchar(255)    not null,
    package_version              varchar(100)    not null,
    package_build                bigint          not null,
    package_sha256               char(64)        not null,
    package_path                 varchar(1024)   not null,
    old_version                  varchar(100)    null,
    old_build                    bigint          null,
    status                       varchar(32)     not null,
    backup_enabled               boolean         not null default true,
    backup_timeout_seconds       int             not null default 600,
    health_timeout_seconds       int             not null default 90,
    note                         varchar(500)    null,
    delete_package_after_upgrade boolean         not null default false,
    release_path                 varchar(1024)   null,
    backup_path                  varchar(1024)   null,
    backup_bytes                 bigint          null,
    backup_sha256                char(64)        null,
    backup_completed_at          datetime        null,
    message                      varchar(1000)   null,
    created_at                   datetime        not null,
    started_at                   datetime        null,
    finished_at                  datetime        null
);

create table t_api_key
(
    id           bigint unsigned auto_increment primary key,
    user_id      bigint unsigned not null,
    name         varchar(100)    not null,
    key_hash     char(64)        not null,
    created_at   datetime        not null default CURRENT_TIMESTAMP,
    last_used_at datetime        null,
    revoked_at   datetime        null,
    constraint t_api_key_hash_idx unique (key_hash)
);

create table t_passkey
(
    id              bigint unsigned not null auto_increment primary key,
    blogger_id      int             not null,
    credential_id   varbinary(1023) not null unique,
    public_key_cose blob            not null,
    name            varchar(80)     not null,
    signature_count bigint unsigned not null,
    backup_eligible boolean         not null,
    backed_up       boolean         not null,
    created_at      datetime(6)     not null,
    last_used_at    datetime(6)     null,
    revoked_at      datetime(6)     null,
    foreign key (blogger_id) references t_passkey_account (blogger_id) on delete cascade
) engine = InnoDB
  default charset = utf8mb4;

rename table t_option to t_setting;

alter table blogger
    add column passkey_user_handle binary(32) null unique;
