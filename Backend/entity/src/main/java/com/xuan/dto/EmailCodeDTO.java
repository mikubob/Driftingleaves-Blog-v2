package com.xuan.dto;

import com.xuan.enumeration.EmailCodePurpose;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.io.Serial;

/**
 * 邮箱验证码只按服务端允许的用途发送，不能跨用途登录或注册。
 */
@Data
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class EmailCodeDTO extends EmailAddressDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    // 验证码用途
    @NotNull
    private EmailCodePurpose purpose;
}
