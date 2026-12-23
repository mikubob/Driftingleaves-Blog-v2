package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 移动端审核列表项视图对象 - 用于封装返回给前端的移动端审核卡片列表精简数据
 * 仅返回手机审核列表卡片所需的记录标识、创建时间、作者昵称头像、内容摘要与私密标记，私密留言的摘要为空，适用于移动端快速审核场景。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MobileReviewItemVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 待审记录主键 ID
     */
    private Long id;

    /**
     * 记录创建时间
     */
    private LocalDateTime createTime;

    /**
     * 提交者昵称
     */
    private String nickname;

    /**
     * 提交者头像地址
     */
    private String avatar;

    /**
     * 待审内容摘要（私密留言时为空）
     */
    private String preview;

    /**
     * 是否为私密留言
     */
    private boolean secret;
}
