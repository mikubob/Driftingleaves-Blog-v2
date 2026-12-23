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
 * 私有与后台留言视图对象 - 用于封装返回给前端的本人留言及后台管理留言数据
 * 包含留言内容、渲染 HTML、悄悄话标记、审核状态、回复通知意愿及定位页码；通知意愿不能据此认定邮箱已验证，hasChildren 仅在后台列表计算，适用于个人留言管理与后台留言审核场景。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MessagePrivateVO implements Serializable {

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
     * 是否开启回复通知（仅反映通知意愿，不代表邮箱已验证）
     */
    private Integer notifyReply;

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
     * 是否有直接回复（仅在后台列表查询时计算）
     */
    private Boolean hasChildren;

    /**
     * 被回复目标信息
     */
    private DiscussionReplyTargetVO replyTarget;

    /**
     * 是否站点作者
     */
    private boolean siteAuthor;

    /**
     * 是否站点管理员
     */
    private boolean siteAdmin;

    /**
     * 根留言 ID
     */
    private Long rootParentId;

    /**
     * 留言所在页码
     */
    private Integer page;
}
