package com.xuan.vo;

import java.time.LocalDateTime;

/** 手机列表只返回卡片需要的字段，私密留言的摘要为空。 */
public record MobileReviewItemVO(Long id, LocalDateTime createTime, String nickname,
                                 String avatar, String preview, boolean secret) {
}
