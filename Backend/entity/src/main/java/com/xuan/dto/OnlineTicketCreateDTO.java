package com.xuan.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;

/**
 * 在线票据创建请求参数对象 - 用于申请实时在线状态连接票据
 * 仅接收访客指纹、浏览器标识、站点编码和页面路径等统计参数，登录身份由服务端 HTTP 会话确定
 */
@Data
@NoArgsConstructor
public class OnlineTicketCreateDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 访客指纹标识，16-150 位字母、数字或连字符
     */
    @NotNull
    @Pattern(regexp = "[A-Za-z0-9-]{16,150}", message = "{validation.visitorRefresh}")
    private String fingerprint;

    /**
     * 三站共用的在线浏览器标识，32 位小写十六进制字符
     */
    @Pattern(regexp = "[a-f0-9]{32}", message = "{validation.onlineBrowserRefresh}")
    @ToString.Exclude
    private String browserId;

    /**
     * 站点编码（home、blog 或 cv）
     */
    @NotNull
    @Pattern(regexp = "home|blog|cv", message = "{validation.site}")
    private String siteCode;

    /**
     * 当前访问的页面路径，长度 1-2048 个字符
     */
    @NotNull
    @Size(min = 1, max = 2048)
    private String pagePath;
}
