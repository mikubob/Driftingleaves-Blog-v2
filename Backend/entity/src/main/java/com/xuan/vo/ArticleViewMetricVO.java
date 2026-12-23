package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 文章浏览指标视图对象 - 用于封装返回给前端的单篇文章浏览统计数据
 * 包含文章标识、标题、URL 别名及按当前保留明细统计的浏览量（十进制字符串），适用于后台数据统计与文章浏览排行展示。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ArticleViewMetricVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 文章 ID
     */
    private Long articleId;

    /**
     * 文章标题
     */
    private String title;

    /**
     * 文章 URL 别名
     */
    private String slug;

    /**
     * 浏览量（十进制字符串）
     */
    private String pageViewCount;
}
