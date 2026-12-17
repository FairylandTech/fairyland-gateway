package com.fairylandfuture.gateway.infrastructure.persistence.dataobject.site;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fairylandfuture.gateway.common.enums.IpRuleAction;
import com.fairylandfuture.gateway.infrastructure.persistence.dataobject.BaseDO;
import lombok.Getter;
import lombok.Setter;

/**
 * 站点 IP 黑白名单表,(site_id, position) 不重复。
 */
@Getter
@Setter
@TableName("site_ip_rules")
public class SiteIpRuleDO extends BaseDO {

    @TableField("site_id")
    private Long siteId;
    @TableField("position")
    private Integer position;
    @TableField("action")
    private IpRuleAction action;
    @TableField("cidr")
    private String cidr;
}
