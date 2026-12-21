package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/** 手机提醒窗口只返回待审记录的标识和创建时间。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MobilePendingItemVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 记录 ID */
    private Long id;

    /** 创建时间 */
    private LocalDateTime createTime;
}
