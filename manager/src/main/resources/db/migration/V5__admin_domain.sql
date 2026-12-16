-- 管理域名不属于任何站点,也需要证书。外键移到单独的列:站点的域名两列相同,管理域名为空。
-- 删除站点的域名时,仍会一起删除它的证书
alter table certificates drop constraint certificates_domain_fkey;
alter table certificates add column site_domain text references site_domains (domain) on delete cascade;
update certificates set site_domain = domain;
alter table certificates add check (site_domain = domain);
create index on certificates (site_domain);
