alter table site_rules alter column upstream_id drop not null;
alter table site_rules add column spa_fallback boolean not null default false;
alter table site_rules alter column spa_fallback drop default;
alter table site_rules drop constraint site_rules_type_check;
alter table site_rules add constraint site_rules_type_check check (
    case type
        when 'PROXY' then upstream_id is not null and not spa_fallback
        when 'STATIC' then upstream_id is null and not websocket
        else false
    end);

-- 正在使用的发布版本,没有发布过时为空
alter table sites add column current_release int;

create table releases (
    site_id    bigint      not null references sites (id) on delete cascade,
    number     int         not null,
    size       bigint      not null,
    file_count int         not null,
    sha256     text        not null,
    created_at timestamptz not null default now(),
    primary key (site_id, number)
);
