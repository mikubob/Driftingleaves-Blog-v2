package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 第三方账号绑定结果视图对象 - 用于封装返回给前端的 OAuth 绑定回调结果数据
 * 包含第三方授权操作类型及绑定成功后的平台绑定信息（仅返回 binding），适用于第三方账号绑定回调场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OAuthBindResultVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 第三方授权操作类型
     */
    private String operation;

    /**
     * 第三方平台绑定信息
     */
    private OAuthBindingVO binding;
}
