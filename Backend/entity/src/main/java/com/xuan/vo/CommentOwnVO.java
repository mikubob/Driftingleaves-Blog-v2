package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 本人评论视图对象 - 用于封装返回给前端的当前用户个人评论数据
 * 包含评论正文、所属文章定位信息、属地、设备环境及审核状态，不顺带返回文章正文或其他用户资料，适用于个人中心评论管理场景。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class CommentOwnVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 评论 ID
     */
    private Long commentId;

    /**
     * 文章 ID
     */
    private Long articleId;

    /**
     * 评论用户 ID
     */
    private Long userId;

    /**
     * 父评论 ID
     */
    private Long parentId;

    /**
     * 所属文章标题
     */
    private String articleTitle;

    /**
     * 所属文章 URL 别名
     */
    private String articleSlug;

    /**
     * 根评论 ID
     */
    private Long rootParentId;

    /**
     * 评论所在页码
     */
    private Integer page;

    /**
     * 评论内容
     */
    private String content;

    /**
     * 评论属地信息
     */
    private String location;

    /**
     * 客户端操作系统
     */
    private String userAgentOs;

    /**
     * 客户端浏览器
     */
    private String userAgentBrowser;

    /**
     * 审核状态
     */
    private Integer status;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;
}
