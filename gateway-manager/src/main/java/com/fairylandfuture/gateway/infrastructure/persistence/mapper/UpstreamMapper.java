package com.fairylandfuture.gateway.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fairylandfuture.gateway.infrastructure.persistence.dataobject.upstream.UpstreamDO;
import org.apache.ibatis.annotations.Select;

import java.util.List;

public interface UpstreamMapper extends BaseMapper<UpstreamDO> {

    @Select("""
            select distinct s.name from sites s join site_rules r on r.site_id = s.id
            where r.upstream_id = #{upstreamId} order by s.name""")
    List<String> selectSiteNamesUsing(long upstreamId);
}
