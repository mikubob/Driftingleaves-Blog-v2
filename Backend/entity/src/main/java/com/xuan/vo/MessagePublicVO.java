package com.xuan.vo;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 公开留言视图对象 - 用于封装返回给前端的前台留言板展示数据
 * 包含公开留言内容、作者信息、当前读者可见的全部回复数量及可回复标记，仅在全部上级留言可见时返回，适用于前台留言板展示场景。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MessagePublicVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 留言 ID
     */
    private Long messageId;

    /**
     * 父级留言 ID
     */
    private Long parentId;

    /**
     * 留言作者公开展示信息
     */
    private ArticlePublicVO.Author author;

    /**
     * 留言原始内容
     */
    private String content;

    /**
     * 留言渲染后的安全 HTML 内容
     */
    private String htmlContent;

    /**
     * 留言内容格式
     */
    private Integer contentFormat;

    /**
     * 是否悄悄话
     */
    private Integer isSecret;

    /**
     * 审核状态
     */
    private Integer status;

    /**
     * 最近编辑时间
     */
    private LocalDateTime editedAt;

    /**
     * 是否为当前用户的本人记录
     */
    @JsonProperty("isOwn")
    private boolean isOwn;

    /**
     * 判断留言是否属于当前用户。
     *
     * @return 当前用户是否为留言作者
     */
    @JsonProperty("isOwn")
    public boolean isOwn() {
        return isOwn;
    }

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;

    /**
     * 留言属地信息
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
     * 当前读者可见的回复数量
     */
    private Long replyCount;

    /**
     * 被回复目标信息
     */
    private DiscussionReplyTargetVO replyTarget;

    /**
     * 是否可回复
     */
    private boolean replyable;

    /**
     * 是否站点作者
     */
    private boolean siteAuthor;

    /**
     * 是否站点管理员
     */
    private boolean siteAdmin;
}
