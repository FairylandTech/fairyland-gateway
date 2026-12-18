package com.fairylandfuture.gateway.domain.repository;

import com.fairylandfuture.gateway.domain.model.upstream.UpstreamDomain;

import java.util.List;
import java.util.Optional;

public interface UpstreamRepository {

    /**
     * 按编号排序。
     */
    List<UpstreamDomain> findAll();

    Optional<UpstreamDomain> findById(long id);

    long count();

    Optional<Long> findIdByName(String name);

    /**
     * 正在使用该后端的站点名称。
     */
    List<String> findSiteNamesUsing(long id);

    /**
     * 返回新后端的编号。
     */
    long add(UpstreamDomain upstream);

    void update(UpstreamDomain upstream);

    void remove(long id);
}
