create table upstreams (
    id         bigint generated always as identity primary key,
    name       text        not null unique,
    created_at timestamptz not null default now()
);

create table upstream_targets (
    upstream_id bigint not null references upstreams (id) on delete cascade,
    position    int    not null,
    host        text   not null,
    port        int    not null check (port between 1 and 65535),
    primary key (upstream_id, position)
);

create table sites (
    id          bigint generated always as identity primary key,
    name        text        not null,
    force_https boolean     not null,
    created_at  timestamptz not null default now(),
    updated_at  timestamptz not null default now()
);

-- 域名统一存小写的 punycode,主键保证一个域名只属于一个站点
create table site_domains (
    domain   text primary key,
    site_id  bigint not null references sites (id) on delete cascade,
    position int    not null
);
create index on site_domains (site_id);

create table site_rules (
    site_id     bigint  not null references sites (id) on delete cascade,
    position    int     not null,
    path        text    not null,
    type        text    not null check (type in ('PROXY')),
    upstream_id bigint  not null references upstreams (id),
    websocket   boolean not null,
    primary key (site_id, position),
    unique (site_id, path)
);
create index on site_rules (upstream_id);
