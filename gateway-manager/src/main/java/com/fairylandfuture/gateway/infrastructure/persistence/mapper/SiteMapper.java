package com.fairylandfuture.gateway.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fairylandfuture.gateway.infrastructure.persistence.dataobject.site.SiteDO;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

public interface SiteMapper extends BaseMapper<SiteDO> {

    String SELECT = "select s.*, u.name as owner_name from sites s join users u on u.id = s.owner_id ";

    @Select(SELECT + "order by s.id")
    List<SiteDO> selectAllWithOwner();

    @Select(SELECT + "where s.id = #{id}")
    SiteDO selectWithOwner(long id);

    @Select("select s.name from site_domains d join sites s on s.id = d.site_id where d.domain = #{domain}")
    String selectNameByDomain(String domain);

    /**
     * 锁定该行,直到事务结束。
     */
    @Select("select id from sites where id = #{id} for update")
    Long selectIdForUpdate(long id);

    @Update("""
            update sites set name = #{name}, owner_id = #{ownerId}, force_https = #{forceHttps},
                external_ref = #{externalRef,jdbcType=VARCHAR}, updated_at = now()
            where id = #{id}""")
    void updateDefinition(SiteDO site);

    @Update("update sites set updated_at = now() where id = #{id}")
    void touch(long id);
}
