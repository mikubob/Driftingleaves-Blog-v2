package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/** 后台文章作者和友链申请人仅展示账号 ID 和昵称。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserSummaryVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 用户 ID */
    private Long userId;

    /** 昵称 */
    private String nickname;
}
