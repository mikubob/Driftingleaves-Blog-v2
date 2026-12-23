package com.xuan.dto;

import com.xuan.entity.BlogMessage;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 留言查询行对象 - 用于承载留言及其作者的公开展示资料与身份标识
 * 继承留言实体基础字段，扩展作者昵称头像、子回复统计、被回复摘要及站点角色标记，不包含邮箱或 IP 等敏感信息
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class MessageRow extends BlogMessage {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 留言作者昵称
     */
    private String authorNickname;

    /**
     * 留言作者头像地址
     */
    private String authorAvatar;

    /**
     * 是否存在子回复
     */
    private Boolean hasChildren;

    /**
     * 子回复总数
     */
    private Long replyCount;

    /**
     * 被回复人昵称
     */
    private String replyToNickname;

    /**
     * 被回复留言内容摘要
     */
    private String replyToContent;

    /**
     * 当前用户是否允许对该留言进行回复
     */
    private Boolean replyable;

    /**
     * 发布者是否为站点作者
     */
    private boolean siteAuthor;

    /**
     * 发布者是否为站点管理员
     */
    private boolean siteAdmin;
}
