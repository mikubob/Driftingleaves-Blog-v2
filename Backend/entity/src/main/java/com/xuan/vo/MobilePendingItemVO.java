package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 移动端待审提醒项视图对象 - 用于封装返回给前端的移动端待审提醒精简数据
 * 仅返回手机提醒窗口所需的待审记录主键标识和创建时间，适用于移动端待审轮询与提醒场景。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MobilePendingItemVO implements Serializable {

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
}
