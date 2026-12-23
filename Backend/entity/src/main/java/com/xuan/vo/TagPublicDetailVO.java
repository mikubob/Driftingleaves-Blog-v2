package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 公开标签详情视图对象 - 用于封装返回给前端的公开标签信息与文章计数数据
 * 包含标签标识、名称、URL 别名及公开文章数量（仅统计当前公开文章），适用于前台标签列表与标签详情页展示场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TagPublicDetailVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 标签ID
     */
    private Long tagId;

    /**
     * 标签名称
     */
    private String tagName;

    /**
     * 标签URL别名
     */
    private String slug;

    /**
     * 当前公开文章数（十进制大整数字符串）
     */
    private String articleCount;
}
