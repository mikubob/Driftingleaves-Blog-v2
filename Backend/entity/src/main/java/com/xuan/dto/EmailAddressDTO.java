package com.xuan.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.util.Locale;

/**
 * 邮箱地址请求参数对象 - 封装注册、登录及换绑流程共用的收件邮箱参数
 * 包含统一校验并规范化（去首尾空白并转小写）的电子邮箱字段，作为邮箱验证码发送及邮箱登录等请求参数的基类
 */
@Data
@NoArgsConstructor
public class EmailAddressDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 电子邮箱地址（必填，规范化为去空白小写，最长 254 位）
     */
    @NotBlank
    @Email
    @Size(max = 254)
    private String email;

    /**
     * 设置邮箱地址，去掉首尾空白并转为小写。
     *
     * @param email 请求传入的邮箱地址
     */
    public void setEmail(String email) {
        this.email = email == null ? null : email.strip().toLowerCase(Locale.ROOT);
    }
}
