package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 第三方账号绑定视图对象 - 用于封装返回给前端的已绑定第三方平台数据
 * 仅包含第三方平台来源标识及绑定创建时间，适用于个人中心第三方账号绑定列表展示场景
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OAuthBindingVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 第三方平台来源标识
     */
    private String source;

    /**
     * 绑定创建时间
     */
    private LocalDateTime createTime;
}
