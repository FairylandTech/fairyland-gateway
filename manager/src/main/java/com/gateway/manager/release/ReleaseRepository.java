package com.gateway.manager.release;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class ReleaseRepository {

    record Current(long siteId, int number) {
    }

    private final JdbcClient jdbc;

    ReleaseRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 锁定站点,直到事务结束。同一站点的发布和切换依次执行。 */
    boolean lockSite(long siteId) {
        return jdbc.sql("select id from sites where id = ? for update")
                .param(siteId).query(Long.class).optional().isPresent();
    }

    /** 新版本在前。 */
    List<Release> findAll(long siteId) {
        return jdbc.sql("""
                        select r.number, r.size, r.file_count, r.sha256,
                               r.number is not distinct from s.current_release, r.created_at
                        from releases r join sites s on s.id = r.site_id
                        where r.site_id = ? order by r.number desc""")
                .param(siteId)
                .query((rs, n) -> new Release(rs.getInt(1), rs.getLong(2), rs.getInt(3), rs.getString(4),
                        rs.getBoolean(5), rs.getTimestamp(6).toInstant()))
                .list();
    }

    void insert(long siteId, int number, long size, int fileCount, String sha256) {
        jdbc.sql("insert into releases (site_id, number, size, file_count, sha256) values (?, ?, ?, ?, ?)")
                .params(siteId, number, size, fileCount, sha256).update();
    }

    void delete(long siteId, int number) {
        jdbc.sql("delete from releases where site_id = ? and number = ?").params(siteId, number).update();
    }

    void setCurrent(long siteId, int number) {
        jdbc.sql("update sites set current_release = ? where id = ?").params(number, siteId).update();
    }

    Optional<Integer> findCurrent(long siteId) {
        return jdbc.sql("select current_release from sites where id = ? and current_release is not null")
                .param(siteId).query(Integer.class).optional();
    }

    List<Current> findAllCurrent() {
        return jdbc.sql("select id, current_release from sites where current_release is not null order by id")
                .query((rs, n) -> new Current(rs.getLong(1), rs.getInt(2))).list();
    }
}
