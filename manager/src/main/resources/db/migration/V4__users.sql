create table users (
    id         bigint generated always as identity primary key,
    name       text        not null unique,
    role       text        not null check (role in ('ADMIN', 'USER')),
    enabled    boolean     not null default true,
    created_at timestamptz not null default now()
);

-- 内置管理员,id 固定为 1,使用 .env 里的 GATEWAY_ADMIN_KEY
insert into users (name, role) values ('admin', 'ADMIN');

create table api_keys (
    id           bigint generated always as identity primary key,
    user_id      bigint      not null references users (id) on delete cascade,
    name         text        not null,
    prefix       text        not null,
    hash         bytea       not null unique,
    created_at   timestamptz not null default now(),
    expires_at   timestamptz,
    last_used_at timestamptz
);
create index on api_keys (user_id);

-- 已有站点归内置管理员
alter table sites add column owner_id bigint references users (id);
update sites set owner_id = 1;
alter table sites alter column owner_id set not null;
create index on sites (owner_id);

create table audit_logs (
    id         bigint generated always as identity primary key,
    created_at timestamptz not null default now(),
    user_name  text        not null,
    method     text        not null,
    path       text        not null,
    status     int         not null,
    detail     text,
    ip         text        not null
);
