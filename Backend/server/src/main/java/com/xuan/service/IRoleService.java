package com.xuan.service;

import com.xuan.dto.KeywordStatusQueryDTO;
import com.xuan.dto.RoleCreateDTO;
import com.xuan.dto.RoleGrantDTO;
import com.xuan.dto.RoleUpdateDTO;
import com.xuan.result.PageResult;
import com.xuan.vo.RoleVO;

import java.util.List;

/**
 * 角色服务接口 - 定义后台角色生命周期及权限菜单授权管理相关的业务操作方法
 * 涵盖角色增删改查、数据范围变更会话失效控制以及保留最后一名有效管理员的安全兜底约束
 */
public interface IRoleService {

    /**
     * 分页查询后台角色列表
     * 校验后台入口及角色查询权限后在同一只读事务中读取角色及其关联集合，保留关联中的禁用项
     *
     * @param query 已完成校验的分页、字面关键词及状态筛选条件
     * @return 角色视图分页结果
     */
    PageResult<RoleVO> listRoles(KeywordStatusQueryDTO query);

    /**
     * 根据角色 ID 查询角色完整详情
     * 在同一只读事务中读取角色基本资料、已授予权限及菜单集合，角色不存在时返回 404
     *
     * @param roleId 目标全局角色 ID
     * @return 角色详情视图
     */
    RoleVO detail(long roleId);

    /**
     * 新增一个后台角色
     * 新建角色默认不分配任何权限与菜单，遇到角色编码唯一键冲突时整体回滚
     *
     * @param request 已完成校验与默认值处理的角色创建参数
     * @return 创建成功后的角色详情视图
     */
    RoleVO create(RoleCreateDTO request);

    /**
     * 根据角色 ID 更新角色资料及数据权限范围
     * 完整替换除角色编码外的资料字段，若角色数据范围发生变化则同步撤销受影响用户的全部会话
     *
     * @param roleId 目标角色 ID
     * @param request 角色更新参数（角色编码不可修改）
     * @return 更新后的角色详情视图
     */
    RoleVO update(long roleId, RoleUpdateDTO request);

    /**
     * 整体替换指定角色的权限与菜单授权集合
     * 自动补齐所选菜单的上级路径并校验实际授予权限，严格确保系统至少保留一名有效管理员
     *
     * @param roleId 目标角色 ID
     * @param request 去重后的权限与菜单授权集合，传空数组表示清空全部授权
     * @return 授权更新后的角色详情视图
     */
    RoleVO grants(long roleId, RoleGrantDTO request);

    /**
     * 批量删除后台角色记录
     * 单条与批量操作统一走此入口，校验管理员兜底与关联约束，任一失败则整批回滚
     *
     * @param items 待删除的角色 ID 字符串列表
     */
    void deleteBatch(List<String> items);

    /**
     * 批量修改角色的启用或禁用状态
     * 单条与批量操作统一走此入口，全部目标校验通过后统一写入并处理关联会话失效
     *
     * @param items 待变更状态的角色 ID 字符串列表
     * @param status 目标启用状态值
     */
    void changeStatusBatch(List<String> items, int status);
}
