package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/** 返回手机登录令牌、有效秒数和本人资料。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MobileSessionVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 手机登录令牌 */
    private String token;

    /** 有效期（秒） */
    private int expiresIn;

    /** 当前用户资料 */
    private MeVO user;

    /**
     * 仅输出类型名，避免泄露登录凭据。
     *
     * @return 隐藏令牌后的会话摘要
     */
    @Override
    public String toString() {
        return "MobileSessionVO";
    }
}
