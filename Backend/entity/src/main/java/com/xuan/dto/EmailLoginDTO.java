package com.xuan.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.io.Serial;

/**
 * 邮箱登录仍须通过图形验证码，邮件中的六位数字保留前导零。
 */
@Data
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class EmailLoginDTO extends EmailAddressDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    // 邮箱验证码
    @NotNull
    @Pattern(regexp = "[0-9]{6}", message = "{validation.emailCode}")
    @ToString.Exclude
    private String emailCode;
}
