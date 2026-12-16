package com.gateway.manager.user;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class UserRepository {

    private static final String SELECT = "select id, name, role, enabled, created_at from users ";

    private final JdbcClient jdbc;

    UserRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<User> findAll() {
        return jdbc.sql(SELECT + "order by id").query(UserRepository::map).list();
    }

    Optional<User> findById(long id) {
        return jdbc.sql(SELECT + "where id = ?").param(id).query(UserRepository::map).optional();
    }

    public Optional<User> findByName(String name) {
        return jdbc.sql(SELECT + "where name = ?").param(name).query(UserRepository::map).optional();
    }

    long insert(String name, Role role) {
        return jdbc.sql("insert into users (name, role) values (?, ?) returning id")
                .params(name, role.name()).query(Long.class).single();
    }

    void update(long id, Role role, boolean enabled) {
        jdbc.sql("update users set role = ?, enabled = ? where id = ?").params(role.name(), enabled, id).update();
    }

    void delete(long id) {
        jdbc.sql("delete from users where id = ?").param(id).update();
    }

    private static User map(ResultSet rs, int row) throws SQLException {
        return new User(rs.getLong(1), rs.getString(2), Role.valueOf(rs.getString(3)), rs.getBoolean(4),
                rs.getTimestamp(5).toInstant());
    }
}
