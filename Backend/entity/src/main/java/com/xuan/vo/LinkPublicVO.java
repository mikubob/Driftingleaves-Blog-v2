package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 公开友链视图对象 - 用于封装返回给前端的前台友情链接展示数据
 * 仅包含站点名称、链接地址、头像、简介与排序权重等展示字段，不返回审核状态和内部维护时间，适用于前台友链页展示。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LinkPublicVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 友链 ID
     */
    private Long linkId;

    /**
     * 友链显示名称
     */
    private String linkName;

    /**
     * 友链目标地址 URL
     */
    private String url;

    /**
     * 站点头像或图标 URL
     */
    private String avatar;

    /**
     * 友链站点简介
     */
    private String description;

    /**
     * 排序权重
     */
    private Integer sortOrder;
}
