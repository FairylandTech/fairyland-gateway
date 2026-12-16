create table certificates (
    domain             text primary key references site_domains (domain) on delete cascade,
    -- 以下四项在第一次签发成功后才有值。续期失败时保留旧证书
    directory          text,
    chain              text,
    private_key        bytea,
    expires_at         timestamptz,
    failures           int         not null default 0,
    last_error         text,
    last_attempt_at    timestamptz,
    -- 有证书且没有失败时,是计划续期的时间
    next_attempt_at    timestamptz not null default now(),
    renewal_checked_at timestamptz,
    check (num_nulls(directory, chain, private_key, expires_at) in (0, 4))
);

-- 每个 ACME 地址(测试、正式)各有一个账号
create table acme_accounts (
    directory   text primary key,
    account_url text  not null,
    private_key bytea not null
);

create table acme_challenges (
    token           text primary key,
    key_authorization text      not null,
    created_at      timestamptz not null default now()
);
