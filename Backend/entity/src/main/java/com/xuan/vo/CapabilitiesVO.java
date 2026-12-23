package com.xuan.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;
import java.util.Map;

/**
 * 用户权限能力视图对象 - 用于封装返回给前端的当前用户角色、权限及数据范围数据
 * 包含角色编码列表、权限编码列表与各权限对应的数据范围（每项权限分别计算 ALL 或 SELF，数组按字典序返回），适用于后台前端权限判定与功能控制场景。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CapabilitiesVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 角色编码列表（按字典序返回）
     */
    private List<String> roleCodes;

    /**
     * 权限编码列表（按字典序返回）
     */
    private List<String> permissionCodes;

    /**
     * 各权限对应的数据范围映射（取值为 ALL 或 SELF）
     */
    private Map<String, String> dataScopes;
}
