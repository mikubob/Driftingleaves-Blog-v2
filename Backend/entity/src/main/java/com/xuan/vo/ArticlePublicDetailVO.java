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
 * 公开文章详情视图对象 - 用于封装返回给前端的前台文章详情页数据
 * 继承公开文章基础字段，补充安全正文、阅读统计、上下篇导航及关联推荐文章列表；查询上下篇与推荐不会增加阅读量。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class ArticlePublicDetailVO extends ArticlePublicVO {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 安全处理后的 Markdown 正文内容
     */
    private String markdownContent;

    /**
     * 字数统计
     */
    private Long wordCount;

    /**
     * 预计阅读时间（分钟）
     */
    private Integer readingMinutes;

    /**
     * 上一篇文章导航信息
     */
    private Navigation prevArticle;

    /**
     * 下一篇文章导航信息
     */
    private Navigation nextArticle;

    /**
     * 相关推荐文章列表
     */
    private List<Navigation> relatedArticles;
}
