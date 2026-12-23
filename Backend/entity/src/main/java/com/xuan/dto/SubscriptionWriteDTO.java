package com.xuan.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.util.Locale;

/**
 * 邮件订阅写入请求参数对象 - 用于发起或更新博客更新邮件订阅
 * 包含待订阅的电子邮箱地址，提交邮箱必须与当前账号邮箱一致，经去空白与小写规范化后仍须通过确认邮件完成激活
 */
@Data
@NoArgsConstructor
public class SubscriptionWriteDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 订阅电子邮箱地址，长度 1-254 个字符，自动去首尾空白并转为小写
     */
    @NotNull
    @Email
    @Size(min = 1, max = 254)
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
