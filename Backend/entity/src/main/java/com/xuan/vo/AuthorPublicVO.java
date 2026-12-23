package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 公开作者视图对象 - 用于封装返回给前端的作者发现页展示数据
 * 仅返回作者公开资料及当前公开文章的汇总统计，适用于前台作者列表与发现页展示。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuthorPublicVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 用户 ID
     */
    private Long userId;

    /**
     * 作者昵称
     */
    private String nickname;

    /**
     * 头像 URL
     */
    private String avatar;

    /**
     * 个人简介
     */
    private String intro;

    /**
     * 公开文章总数（十进制字符串）
     */
    private String articleCount;

    /**
     * 最近发布时间
     */
    private LocalDateTime lastPublishTime;
}
