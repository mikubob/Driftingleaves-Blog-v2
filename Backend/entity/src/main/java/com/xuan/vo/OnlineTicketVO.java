package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;

/**
 * 在线连接一次性票据视图对象 - 用于封装返回给前端的实时连接入场票据数据
 * 包含一次性入场票据及其有效秒数（非本站登录凭据），适用于 WebSocket/SSE 等实时连接建连鉴权场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OnlineTicketVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 一次性入场票据（敏感凭据，不参与 toString 输出）
     */
    @ToString.Exclude
    private String ticket;

    /**
     * 票据过期时间（秒）
     */
    private int expiresIn;
}
