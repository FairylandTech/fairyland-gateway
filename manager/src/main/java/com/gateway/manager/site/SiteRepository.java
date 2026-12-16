package com.gateway.manager.site;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toList;

import com.gateway.manager.site.Site.Rule;
import com.gateway.manager.site.Site.RuleType;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class SiteRepository {

    private final JdbcClient jdbc;

    SiteRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Site> findAll() {
        record DomainRow(long siteId, String domain) {
        }
        record RuleRow(long siteId, Rule rule) {
        }
        Map<Long, List<String>> domains = jdbc
                .sql("select site_id, domain from site_domains order by site_id, position")
                .query((rs, n) -> new DomainRow(rs.getLong(1), rs.getString(2)))
                .list().stream() // 不能直接用 query(…).stream(),它会一直占用连接
                .collect(groupingBy(DomainRow::siteId, mapping(DomainRow::domain, toList())));
        Map<Long, List<Rule>> rules = jdbc
                .sql("""
                        select r.site_id, r.path, r.type, r.upstream_id, u.name, r.websocket, r.spa_fallback
                        from site_rules r left join upstreams u on u.id = r.upstream_id
                        order by r.site_id, r.position""")
                .query((rs, n) -> new RuleRow(rs.getLong(1), new Rule(rs.getString(2),
                        RuleType.valueOf(rs.getString(3)), rs.getObject(4, Long.class), rs.getString(5),
                        rs.getBoolean(6), rs.getBoolean(7))))
                .list().stream() // 不能直接用 query(…).stream(),它会一直占用连接
                .collect(groupingBy(RuleRow::siteId, mapping(RuleRow::rule, toList())));
        return jdbc.sql("""
                        select s.id, s.name, s.force_https, s.created_at, s.updated_at, s.current_release,
                               s.owner_id, u.name
                        from sites s join users u on u.id = s.owner_id order by s.id""")
                .query((rs, n) -> {
                    long id = rs.getLong(1);
                    return new Site(id, rs.getString(2), rs.getLong(7), rs.getString(8), domains.getOrDefault(id, List.of()), rs.getBoolean(3),
                            rules.getOrDefault(id, List.of()), rs.getObject(6, Integer.class),
                            rs.getTimestamp(4).toInstant(), rs.getTimestamp(5).toInstant());
                })
                .list();
    }

    public Optional<Site> findById(long id) {
        return findAll().stream().filter(site -> site.id() == id).findFirst();
    }

    /** 返回已被其他站点占用的域名。 */
    List<String> takenDomains(List<String> domains, long exceptSiteId) {
        return jdbc.sql("select domain from site_domains where domain in (:domains) and site_id <> :id order by domain")
                .param("domains", domains).param("id", exceptSiteId).query(String.class).list();
    }

    Optional<Long> findUpstreamId(String name) {
        return jdbc.sql("select id from upstreams where name = ?").param(name).query(Long.class).optional();
    }

    public boolean isOwner(long siteId, long userId) {
        return jdbc.sql("select exists(select 1 from sites where id = ? and owner_id = ?)")
                .params(siteId, userId).query(Boolean.class).single();
    }

    long insert(String name, long ownerId, boolean forceHttps, List<String> domains, List<Rule> rules) {
        long id = jdbc.sql("insert into sites (name, owner_id, force_https) values (?, ?, ?) returning id")
                .params(name, ownerId, forceHttps).query(Long.class).single();
        insertChildren(id, domains, rules);
        return id;
    }

    void update(long id, String name, long ownerId, boolean forceHttps, List<String> domains, List<Rule> rules) {
        jdbc.sql("update sites set name = ?, owner_id = ?, force_https = ?, updated_at = now() where id = ?")
                .params(name, ownerId, forceHttps, id).update();
        // 保留的域名不能先删后加,否则它的证书会被一起删除
        jdbc.sql("delete from site_domains where site_id = :id and domain not in (:domains)")
                .param("id", id).param("domains", domains).update();
        jdbc.sql("delete from site_rules where site_id = ?").param(id).update();
        insertChildren(id, domains, rules);
    }

    void delete(long id) {
        jdbc.sql("delete from sites where id = ?").param(id).update();
    }

    private void insertChildren(long id, List<String> domains, List<Rule> rules) {
        for (int i = 0; i < domains.size(); i++) {
            jdbc.sql("""
                            insert into site_domains (domain, site_id, position) values (?, ?, ?)
                            on conflict (domain) do update set position = excluded.position""")
                    .params(domains.get(i), id, i).update();
        }
        for (int i = 0; i < rules.size(); i++) {
            Rule rule = rules.get(i);
            jdbc.sql("""
                            insert into site_rules (site_id, position, path, type, upstream_id, websocket, spa_fallback)
                            values (?, ?, ?, ?, ?, ?, ?)""")
                    .params(id, i, rule.path(), rule.type().name(), rule.upstreamId(), rule.websocket(),
                            rule.spaFallback())
                    .update();
        }
    }
}
