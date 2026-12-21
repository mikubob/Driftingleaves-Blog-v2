package com.xuan.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;

/**
 * 邮件订阅操作只接受随机票据。
 */
@Data
@NoArgsConstructor
public class SubscriptionTicketDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 一次性票据
    @NotNull
    @Size(min = 1, max = 512)
    @ToString.Exclude
    private String ticket;
}
