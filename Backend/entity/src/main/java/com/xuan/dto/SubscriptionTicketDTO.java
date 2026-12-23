package com.xuan.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;

/**
 * 邮件订阅票据请求参数对象 - 用于通过一次性票据执行确认订阅或退订操作
 * 仅接收邮件链接携带的随机票据字符串，防止伪造订阅状态变更请求
 */
@Data
@NoArgsConstructor
public class SubscriptionTicketDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 一次性随机订阅操作票据，长度 1-512 个字符
     */
    @NotNull
    @Size(min = 1, max = 512)
    @ToString.Exclude
    private String ticket;
}
