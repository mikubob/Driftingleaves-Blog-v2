package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 讨论回复目标视图对象 - 用于封装返回给前端的被回复对象摘要数据
 * 仅返回可见回复目标的昵称与原文摘要，适用于评论与留言回复引用展示场景。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DiscussionReplyTargetVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 被回复用户昵称
     */
    private String nickname;

    /**
     * 被回复原文内容摘要
     */
    private String content;
}
