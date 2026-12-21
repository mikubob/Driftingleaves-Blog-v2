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
 * 留言记录，创建后不可修改回复关系，删除时连同全部子回复一起删除。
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

    // 留言ID
    @TableId(value = "message_id", type = IdType.AUTO)
    private Long messageId;

    // 用户ID
    @TableField("user_id")
    private Long userId;

    // 父级ID
    @TableField("parent_id")
    private Long parentId;

    // 所属会话根留言ID（根留言为 null）
    @TableField("root_id")
    private Long rootId;

    // 内容
    @TableField("content")
    private String content;

    // 属地信息
    @TableField("location")
    private String location;

    // 操作系统
    @TableField("user_agent_os")
    private String userAgentOs;

    // 浏览器
    @TableField("user_agent_browser")
    private String userAgentBrowser;

    // 内容格式
    @TableField("content_format")
    private Integer contentFormat;

    // 是否悄悄话 0-否 1-是
    @TableField("is_secret")
    private Integer isSecret;

    // 是否开启回复通知
    @TableField("notify_reply")
    private Integer notifyReply;

    // 状态
    @TableField("status")
    private Integer status;

    // 编辑时间
    @TableField("edited_at")
    private LocalDateTime editedAt;
}
