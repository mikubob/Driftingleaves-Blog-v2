package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;
import java.util.List;

/**
 * 后台文章详情视图对象 - 用于封装返回给前端的后台文章完整编辑数据
 * 继承后台文章基础资料，同时返回分类 ID、标签 ID 列表与 Markdown 正文内容，需在同一个只读事务或文章加锁事务中读取，适用于后台文章详情查看与编辑场景。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class ArticleAdminDetailVO extends ArticleAdminVO {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 分类 ID
     */
    private Long categoryId;

    /**
     * 标签 ID 列表
     */
    private List<Long> tagIds;

    /**
     * Markdown 正文内容
     */
    private String markdownContent;
}
