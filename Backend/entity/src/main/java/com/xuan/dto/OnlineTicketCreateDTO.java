package com.xuan.dto;

import com.xuan.validation.TextLength;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 在线入口只接收站点统计标识，身份由 HTTP 会话确定。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OnlineTicketCreateDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 访客指纹
    @NotNull
    @Pattern(regexp = "[A-Za-z0-9-]{16,150}", message = "{validation.visitorRefresh}")
    private String fingerprint;

    // 三站共用的在线浏览器标识
    @Pattern(regexp = "[a-f0-9]{32}", message = "{validation.onlineBrowserRefresh}")
    private String browserId;

    // 站点编码
    @NotNull
    @Pattern(regexp = "home|blog|cv", message = "{validation.site}")
    private String siteCode;

    // 页面路径
    @NotNull
    @TextLength(min = 1, max = 2048)
    private String pagePath;
}
