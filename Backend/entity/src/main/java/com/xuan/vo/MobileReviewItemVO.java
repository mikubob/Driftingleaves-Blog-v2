package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/** 手机列表只返回卡片需要的字段，私密留言的摘要为空。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MobileReviewItemVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 记录 ID */
    private Long id;

    /** 创建时间 */
    private LocalDateTime createTime;

    /** 昵称 */
    private String nickname;

    /** 头像地址 */
    private String avatar;

    /** 待审内容摘要 */
    private String preview;

    /** 是否为私密留言 */
    private boolean secret;
}
