package com.xuan.vo;

import java.time.LocalDateTime;

/**
 * 手机列表只返回卡片需要的字段，私密留言的摘要为空。
 *
 * @param id 记录 ID
 * @param createTime 创建时间
 * @param nickname 昵称
 * @param avatar 头像地址
 * @param preview 待审内容摘要
 * @param secret 是否为私密留言
 */
public record MobileReviewItemVO(Long id, LocalDateTime createTime, String nickname,
                                 String avatar, String preview, boolean secret) {
}
