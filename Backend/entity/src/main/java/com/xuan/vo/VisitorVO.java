package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 后台访客资料视图对象 - 用于封装返回给前端的管理端访客画像与封禁状态数据
 * 包含访客指纹、IP、地域、拉黑状态及浏览统计（浏览次数按当前保留的关联明细实时统计，不另存累计值），适用于后台访客列表与风控管理场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VisitorVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 访客ID
     */
    private Long visitorId;

    /**
     * 访客浏览器指纹
     */
    private String fingerprint;

    /**
     * 最近访问IP地址
     */
    private String ipAddress;

    /**
     * 客户端 User-Agent
     */
    private String userAgent;

    /**
     * 所属国家
     */
    private String country;

    /**
     * 所属省份
     */
    private String province;

    /**
     * 所属城市
     */
    private String city;

    /**
     * 总浏览次数（按当前保留的关联访问明细统计）
     */
    private Long totalViews;

    /**
     * 是否已拉黑标识
     */
    private Integer isBlocked;

    /**
     * 拉黑截止时间
     */
    private LocalDateTime blockedUntil;

    /**
     * 被拉黑的IP地址
     */
    private String blockedIpAddress;

    /**
     * 首次访问时间
     */
    private LocalDateTime firstVisitTime;

    /**
     * 最后访问时间
     */
    private LocalDateTime lastVisitTime;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;

}
