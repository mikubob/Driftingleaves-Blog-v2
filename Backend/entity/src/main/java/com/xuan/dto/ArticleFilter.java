package com.xuan.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 文章查询过滤数据传输对象 - 封装服务层与持久层使用的文章内部查询条件
 * 包含公开标识、权限限定作者范围、关键词、分类、标签、作者、状态、可见性、回收站标记及发布时间区间；权限限定的作者范围由服务端提供，客户端只能在此基础上进一步筛选
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ArticleFilter implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 是否仅查询公开已发布文章
     */
    private boolean publicOnly;

    /**
     * 权限限定的作者 ID（由服务端根据数据权限注入）
     */
    private Long scopeAuthor;

    /**
     * 搜索关键词
     */
    private String keyword;

    /**
     * 分类 ID
     */
    private Long categoryId;

    /**
     * 标签 ID
     */
    private Long tagId;

    /**
     * 客户端筛选的作者 ID
     */
    private Long authorId;

    /**
     * 文章状态
     */
    private Integer status;

    /**
     * 可见性
     */
    private Integer visibility;

    /**
     * 回收站标记（0-正常 1-回收站）
     */
    private int trash;

    /**
     * 发布时间起点（包含）
     */
    private LocalDateTime from;

    /**
     * 发布时间终点
     */
    private LocalDateTime until;

    /**
     * 当前查询基准时间
     */
    private LocalDateTime now;
}
