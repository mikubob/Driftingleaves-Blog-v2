package com.xuan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.xuan.entity.base.AuditedEntity;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;
import java.time.LocalDateTime;

/**
 * 留言实体类 - 表示博客留言板中的留言与回复记录信息
 * 映射 blog_message 表，包含留言层级关系、内容格式、悄悄话设置与审核状态；创建后不可修改回复关系，删除时连同全部子回复一并物理删除
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@TableName("blog_message")
public class BlogMessage extends AuditedEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键，留言ID
     */
    @TableId(value = "message_id", type = IdType.AUTO)
    private Long messageId;

    /**
     * 留言作者用户ID，从当前登录会话中读取
     */
    @TableField("user_id")
    private Long userId;

    /**
     * 被回复的父留言ID，根留言为 NULL；创建后不可修改
     */
    @TableField("parent_id")
    private Long parentId;

    /**
     * 所属会话的顶层根留言ID，根留言本身为 NULL
     */
    @TableField("root_id")
    private Long rootId;

    /**
     * 留言正文，可为纯文本或 Markdown 原文
     */
    @TableField("content")
    private String content;

    /**
     * 发布时的IP属地信息，仅保存省市或国家，不含完整IP
     */
    @TableField("location")
    private String location;

    /**
     * 发布时的操作系统类型
     */
    @TableField("user_agent_os")
    private String userAgentOs;

    /**
     * 发布时的浏览器类型
     */
    @TableField("user_agent_browser")
    private String userAgentBrowser;

    /**
     * 内容格式：0-纯文本，1-Markdown；输出时由应用安全渲染
     */
    @TableField("content_format")
    private Integer contentFormat;

    /**
     * 是否悄悄话：0-公开，1-悄悄话；悄悄话仅本人及具备 ALL 管理权限者可见，回复继承私密范围
     */
    @TableField("is_secret")
    private Integer isSecret;

    /**
     * 是否开启回复邮件通知：0-否，1-是
     */
    @TableField("notify_reply")
    private Integer notifyReply;

    /**
     * 审核状态：0-待审核，1-通过，2-驳回
     */
    @TableField("status")
    private Integer status;

    /**
     * 历史作者编辑时间，新发表留言不再支持编辑，未编辑时为 NULL
     */
    @TableField("edited_at")
    private LocalDateTime editedAt;
}
