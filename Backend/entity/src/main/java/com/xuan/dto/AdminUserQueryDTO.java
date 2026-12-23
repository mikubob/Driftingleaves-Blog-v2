package com.xuan.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;

import java.io.Serial;

/**
 * 后台用户查询请求参数对象 - 封装后台用户列表的关键词、状态与角色筛选条件
 * 继承关键词与状态分页查询参数，按字面关键词筛选用户；按角色查找时，已分配但被禁用的角色同样计入关联，适用于后台用户分页查询接口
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

    /**
     * 角色 ID
     */
    private String roleId;
}
