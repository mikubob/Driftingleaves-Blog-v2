package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 公开分类详情视图对象 - 用于封装返回给前端的前台分类详情数据
 * 包含公开分类基础展示字段及该分类下的公开文章数（十进制字符串），不改变既有分类列表的字段结构，适用于前台分类详情页展示。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CategoryPublicDetailVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 分类 ID
     */
    private Long categoryId;

    /**
     * 分类名称
     */
    private String categoryName;

    /**
     * 分类 URL 别名
     */
    private String slug;

    /**
     * 分类描述
     */
    private String description;

    /**
     * 排序权重
     */
    private Integer sortOrder;

    /**
     * 该分类下的公开文章数（十进制字符串）
     */
    private String articleCount;
}
