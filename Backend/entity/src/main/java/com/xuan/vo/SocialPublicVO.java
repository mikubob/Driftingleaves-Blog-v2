package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 公开社交链接视图对象 - 用于封装返回给前端的主页社交外链展示数据
 * 包含社交链接名称、图标、跳转地址及排序权重，适用于前台主页社交入口展示场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SocialPublicVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 社交链接ID
     */
    private Long socialId;

    /**
     * 社交平台名称
     */
    private String name;

    /**
     * 图标标识或地址
     */
    private String icon;

    /**
     * 社交主页链接地址
     */
    private String url;

    /**
     * 排序权重
     */
    private Integer sortOrder;
}
