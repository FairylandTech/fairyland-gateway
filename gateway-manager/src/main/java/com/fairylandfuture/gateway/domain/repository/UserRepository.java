package com.fairylandfuture.gateway.domain.repository;

import com.fairylandfuture.gateway.domain.model.user.UserDomain;

import java.util.List;
import java.util.Optional;

public interface UserRepository {

    /**
     * 按编号排序。
     */
    List<UserDomain> findAll();

    Optional<UserDomain> findById(long id);

    Optional<UserDomain> findByName(String name);

    /**
     * 返回新用户的编号。
     */
    long add(UserDomain user);

    void update(UserDomain user);

    /**
     * 名下还有站点时抛出冲突异常。
     */
    void remove(UserDomain user);
}
