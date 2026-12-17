-- 站点的限流、IP 黑白名单和接口鉴权。

alter table site_rules
    add column require_key  boolean not null default false,
    add column limit_second int check (limit_second > 0),
    add column limit_minute int check (limit_minute > 0),
    add column limit_hour   int check (limit_hour > 0),
    add constraint site_rules_require_key_check check (type = 'PROXY' or not require_key);
comment on column site_rules.require_key is '访问时是否必须带上站点的访问密钥,只用于 PROXY,STATIC 时为 false';
comment on column site_rules.limit_second is '每秒最多的请求数,为空时不限制';
comment on column site_rules.limit_minute is '每分钟最多的请求数,为空时不限制';
comment on column site_rules.limit_hour is '每小时最多的请求数,为空时不限制';

create table site_ip_rules
(
    id         bigint generated always as identity primary key,
    site_id    bigint      not null references sites (id) on delete cascade,
    position   int         not null,
    action     text        not null check (action in ('ALLOW', 'DENY')),
    cidr       text        not null,
    enabled    boolean     not null default true,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    unique (site_id, position)
);
comment on table site_ip_rules is '站点的 IP 黑白名单。修改站点时全部删除并重新添加';
comment on column site_ip_rules.id is '主键 ID';
comment on column site_ip_rules.site_id is '所属站点 ID,删除站点时一起删除';
comment on column site_ip_rules.position is '在站点中的顺序,从 0 开始';
comment on column site_ip_rules.action is '作用:ALLOW 白名单,DENY 黑名单';
comment on column site_ip_rules.cidr is 'IP 或网段,IPv4 或 IPv6';
comment on column site_ip_rules.enabled is '是否启用:true 启用,false 停用。预留,程序暂未使用';
comment on column site_ip_rules.created_at is '创建时间';
comment on column site_ip_rules.updated_at is '更新时间';

create table site_keys
(
    id         bigint generated always as identity primary key,
    site_id    bigint      not null references sites (id) on delete cascade,
    name       text        not null,
    prefix     text        not null,
    secret     bytea       not null,
    enabled    boolean     not null default true,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);
create index on site_keys (site_id);
comment on table site_keys is '站点的访问密钥,访客用它访问需要鉴权的规则。与管理 API 的 api_keys 无关';
comment on column site_keys.id is '主键 ID';
comment on column site_keys.site_id is '所属站点 ID,删除站点时一起删除';
comment on column site_keys.name is '密钥名称,用于区分调用方';
comment on column site_keys.prefix is '密钥的开头部分,用于辨认';
comment on column site_keys.secret is '完整的密钥,用 GATEWAY_MASTER_KEY 加密。Kong 需要原文,所以不能只保存哈希';
comment on column site_keys.enabled is '是否启用:true 启用,false 停用。预留,程序暂未使用';
comment on column site_keys.created_at is '创建时间';
comment on column site_keys.updated_at is '更新时间';
