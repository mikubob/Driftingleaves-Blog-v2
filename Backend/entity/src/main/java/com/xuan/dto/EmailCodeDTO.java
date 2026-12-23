package com.xuan.dto;

import com.xuan.enumeration.EmailCodePurpose;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.io.Serial;

/**
 * 邮箱验证码发送请求参数对象 - 封装发送邮箱验证码所需的收件邮箱与业务用途
 * 继承邮箱地址参数，补充验证码用途枚举，严格按服务端允许的用途发送与核验，防止跨用途登录或注册，适用于发送邮箱验证码接口
 */
@Data
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class EmailCodeDTO extends EmailAddressDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 验证码业务用途
     */
    @NotNull
    private EmailCodePurpose purpose;
}
