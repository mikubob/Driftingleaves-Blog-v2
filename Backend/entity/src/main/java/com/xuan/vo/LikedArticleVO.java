package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 本人点赞文章视图对象 - 用于封装返回给前端的当前用户点赞记录与文章资料数据
 * 包含本人点赞时间与完整公开文章资料，不包含他人的点赞明细，适用于个人中心点赞列表展示。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LikedArticleVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 本人点赞时间
     */
    private LocalDateTime likedAt;

    /**
     * 完整公开文章信息
     */
    private ArticlePublicVO article;
}
