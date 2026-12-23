package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 第三方认证平台视图对象 - 用于封装返回给前端的可用 OAuth 登录平台数据
 * 仅列出配置齐全的平台标识及展示名称，不返回应用凭据，适用于登录页与绑定页第三方入口展示场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProviderVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 第三方平台来源标识
     */
    private String source;

    /**
     * 平台展示名称
     */
    private String displayName;
}
