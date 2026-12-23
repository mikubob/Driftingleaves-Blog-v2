package com.xuan.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.io.Serial;

/**
 * 邮箱验证码登录请求参数对象 - 封装邮箱免密登录提交的邮箱地址与验证码
 * 继承邮箱地址参数，补充 6 位数字邮箱验证码（保留前导零），登录流程仍须通过图形验证码校验，适用于邮箱验证码登录接口
 */
@Data
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class EmailLoginDTO extends EmailAddressDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 邮箱验证码（6 位数字，保留前导零）
     */
    @NotNull
    @Pattern(regexp = "[0-9]{6}", message = "{validation.emailCode}")
    @ToString.Exclude
    private String emailCode;
}
