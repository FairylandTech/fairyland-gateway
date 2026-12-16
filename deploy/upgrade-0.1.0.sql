-- 把 0.1.0 的数据库升级为 V1__init.sql 的结构,只执行一次。用法见 docs/operations.md 的“从 0.1.0 升级”。
-- 表和字段的注释不在这里,升级时直接取自 V1__init.sql。

-- 原来用域名等内容作主键的表,改为 id 作主键,原来的主键改为唯一约束
alter table certificates drop constraint certificates_site_domain_fkey;

alter table upstream_targets drop constraint upstream_targets_pkey;
alter table upstream_targets add column id bigint generated always as identity primary key, add unique (upstream_id, position);

alter table site_domains drop constraint site_domains_pkey;
alter table site_domains add column id bigint generated always as identity primary key, add unique (domain);

alter table site_rules drop constraint site_rules_pkey;
alter table site_rules add column id bigint generated always as identity primary key, add unique (site_id, position);

alter table releases drop constraint releases_pkey;
alter table releases add column id bigint generated always as identity primary key, add unique (site_id, number);

alter table certificates drop constraint certificates_pkey;
alter table certificates add column id bigint generated always as identity primary key, add unique (domain);

alter table acme_accounts drop constraint acme_accounts_pkey;
alter table acme_accounts add column id bigint generated always as identity primary key, add unique (directory);

alter table acme_challenges drop constraint acme_challenges_pkey;
alter table acme_challenges add column id bigint generated always as identity primary key, add unique (token);

alter table certificates add foreign key (site_domain) references site_domains (domain) on delete cascade;

-- 公共字段,已有的跳过
do
$$
    declare
        t text;
    begin
        foreach t in array array ['users', 'api_keys', 'upstreams', 'upstream_targets', 'sites', 'site_domains',
            'site_rules', 'releases', 'certificates', 'acme_accounts', 'acme_challenges', 'audit_logs']
            loop
                execute format('alter table %I add column if not exists enabled boolean not null default true', t);
                execute format('alter table %I add column if not exists created_at timestamptz not null default now()', t);
                execute format('alter table %I add column if not exists updated_at timestamptz not null default now()', t);
            end loop;
    end
$$;

-- 5 个建表脚本合并成了 1 个,迁移记录只保留 V1
delete from flyway_schema_history where version <> '1';
update flyway_schema_history set checksum = null where version = '1';
