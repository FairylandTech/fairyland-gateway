package com.gateway.manager.upstream;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toList;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class UpstreamRepository {

    private final JdbcClient jdbc;

    UpstreamRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Upstream> findAll() {
        record Row(long upstreamId, Target target) {
        }
        Map<Long, List<Target>> targets = jdbc
                .sql("select upstream_id, host, port from upstream_targets order by upstream_id, position")
                .query((rs, n) -> new Row(rs.getLong(1), new Target(rs.getString(2), rs.getInt(3))))
                .list().stream() // 不能直接用 query(…).stream(),它会一直占用连接
                .collect(groupingBy(Row::upstreamId, mapping(Row::target, toList())));
        return jdbc.sql("select id, name from upstreams order by id")
                .query((rs, n) -> new Upstream(rs.getLong(1), rs.getString(2), targets.getOrDefault(rs.getLong(1), List.of())))
                .list();
    }

    public Optional<Upstream> findById(long id) {
        return findAll().stream().filter(upstream -> upstream.id() == id).findFirst();
    }

    boolean nameTaken(String name, long exceptId) {
        return jdbc.sql("select exists(select 1 from upstreams where name = ? and id <> ?)")
                .params(name, exceptId).query(Boolean.class).single();
    }

    List<String> sitesUsing(long id) {
        return jdbc.sql("""
                        select distinct s.name from sites s join site_rules r on r.site_id = s.id
                        where r.upstream_id = ? order by s.name""")
                .param(id).query(String.class).list();
    }

    long insert(String name, List<Target> targets) {
        long id = jdbc.sql("insert into upstreams (name) values (?) returning id")
                .param(name).query(Long.class).single();
        insertTargets(id, targets);
        return id;
    }

    void update(long id, String name, List<Target> targets) {
        jdbc.sql("update upstreams set name = ? where id = ?").params(name, id).update();
        jdbc.sql("delete from upstream_targets where upstream_id = ?").param(id).update();
        insertTargets(id, targets);
    }

    void delete(long id) {
        jdbc.sql("delete from upstreams where id = ?").param(id).update();
    }

    private void insertTargets(long id, List<Target> targets) {
        for (int i = 0; i < targets.size(); i++) {
            jdbc.sql("insert into upstream_targets (upstream_id, position, host, port) values (?, ?, ?, ?)")
                    .params(id, i, targets.get(i).host(), targets.get(i).port()).update();
        }
    }
}
