package com.fairylandfuture.gateway.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fairylandfuture.gateway.infrastructure.persistence.dataobject.site.SiteIpRuleDO;
import org.apache.ibatis.annotations.Select;

import java.util.List;

public interface SiteIpRuleMapper extends BaseMapper<SiteIpRuleDO> {

    @Select("""
            select r.* from site_ip_rules r join sites s on s.id = r.site_id
            where s.owner_id = #{ownerId}
            order by r.site_id, r.position""")
    List<SiteIpRuleDO> selectByOwner(long ownerId);
}
