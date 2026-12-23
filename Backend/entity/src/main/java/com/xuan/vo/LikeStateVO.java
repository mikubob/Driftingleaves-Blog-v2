package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 点赞状态视图对象 - 用于封装返回给前端的文章点赞状态与计数数据
 * 包含当前用户的点赞标记及同一次读取时的真实点赞明细数量，适用于前台文章点赞按钮状态同步与点赞操作响应。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LikeStateVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 当前用户是否已点赞
     */
    private boolean liked;

    /**
     * 当前真实点赞总数
     */
    private Long likeCount;
}
