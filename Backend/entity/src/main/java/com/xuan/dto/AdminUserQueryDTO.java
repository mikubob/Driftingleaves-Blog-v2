package com.xuan.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 按字面关键词筛选用户；按角色查找时，已经分配但被禁用的角色也算关联。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class AdminUserQueryDTO extends KeywordStatusQueryDTO {

    @Serial
    private static final long serialVersionUID = 1L;

    // 角色ID
    private String roleId;
}
