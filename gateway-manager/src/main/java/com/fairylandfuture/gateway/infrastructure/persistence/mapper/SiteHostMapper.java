package com.fairylandfuture.gateway.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fairylandfuture.gateway.infrastructure.persistence.dataobject.site.SiteHostDO;
import org.apache.ibatis.annotations.Insert;

public interface SiteHostMapper extends BaseMapper<SiteHostDO> {

    /**
     * 域名已存在时只更新顺序。调用前要确认它没有被其他站点使用。
     */
    @Insert("""
            insert into site_domains (domain, site_id, position) values (#{domain}, #{siteId}, #{position})
            on conflict (domain) do update set position = excluded.position, updated_at = now()""")
    void upsert(SiteHostDO domain);
}
