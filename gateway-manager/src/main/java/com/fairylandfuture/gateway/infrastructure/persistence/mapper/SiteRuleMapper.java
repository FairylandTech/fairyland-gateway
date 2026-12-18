package com.fairylandfuture.gateway.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fairylandfuture.gateway.infrastructure.persistence.dataobject.site.SiteRuleDO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

public interface SiteRuleMapper extends BaseMapper<SiteRuleDO> {

    /**
     * siteId 为 null 时返回全部站点的规则。
     */
    @Select("""
            select r.*, u.name as upstream_name
            from site_rules r left join upstreams u on u.id = r.upstream_id
            where #{siteId,jdbcType=BIGINT}::bigint is null or r.site_id = #{siteId,jdbcType=BIGINT}::bigint
            order by r.site_id, r.position""")
    List<SiteRuleDO> selectWithUpstream(@Param("siteId") Long siteId);

    @Select("""
            select r.*, u.name as upstream_name
            from site_rules r
                     join sites s on s.id = r.site_id
                     left join upstreams u on u.id = r.upstream_id
            where s.owner_id = #{ownerId}
            order by r.site_id, r.position""")
    List<SiteRuleDO> selectWithUpstreamByOwner(long ownerId);
}
