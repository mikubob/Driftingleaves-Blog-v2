package com.xuan.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 站点地图查询行对象 - 用于承载生成 Sitemap 所需的单条公开资源索引记录
 * 包含资源种类、资源 ID、访问别名和最后更新时间，支持按种类与 ID 分批扫描输出，避免因单文件上限截断公开 URL
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SitemapRow implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 资源种类编码
     */
    private Integer kind;

    /**
     * 资源主键 ID
     */
    private Long resourceId;

    /**
     * 资源公开访问别名（Slug）
     */
    private String slug;

    /**
     * 资源最后更新时间
     */
    private LocalDateTime updatedAt;
}
