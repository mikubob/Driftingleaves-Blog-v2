package com.xuan.service;

import com.xuan.dto.PermissionCreateDTO;
import com.xuan.dto.PermissionQueryDTO;
import com.xuan.dto.PermissionUpdateDTO;
import com.xuan.result.PageResult;
import com.xuan.vo.PermissionVO;

import java.util.List;

/**
 * 权限服务接口 - 定义系统权限字典查询、增删改及启停管理相关的业务操作方法
 * 涵盖全站共用的权限码维护与状态控制，所有操作均严格校验登录态、后台入口及对应权限管理能力
 */
public interface IPermissionService {

    /**
     * 分页查询系统权限字典列表
     * 支持按权限编码、名称、所属模块和启用状态筛选，在同一只读事务中按权限 ID 升序返回
     *
     * @param query 已完成入口校验的分页、字面关键词、模块及状态查询条件
     * @return 系统权限视图分页结果
     */
    PageResult<PermissionVO> listPermissions(PermissionQueryDTO query);

    /**
     * 根据权限 ID 查询权限字典详情
     * 校验后台入口及权限查询能力后读取完整字典资料，目标权限不存在时返回 404
     *
     * @param permissionId 目标全局权限 ID
     * @return 系统权限详情视图
     */
    PermissionVO detail(long permissionId);

    /**
     * 新增一条系统权限字典项
     * 仅维护权限字典元数据而不自动扩展后端能力或授予角色，权限编码冲突时返回 409
     *
     * @param request 已完成校验与默认值处理的权限创建参数
     * @return 创建成功后的权限详情视图
     */
    PermissionVO create(PermissionCreateDTO request);

    /**
     * 根据权限 ID 更新权限字典描述信息
     * 替换允许修改的展示字段，同时严格保留原有权限编码与启用状态不变
     *
     * @param permissionId 目标权限 ID
     * @param request 权限更新参数（不含权限编码与状态字段）
     * @return 更新后的权限详情视图
     */
    PermissionVO update(long permissionId, PermissionUpdateDTO request);

    /**
     * 批量删除系统权限字典项
     * 单条与批量操作统一走此入口，校验关联依赖并在同一事务中清理，任一失败则整批回滚
     *
     * @param items 待删除的权限 ID 字符串列表
     */
    void deleteBatch(List<String> items);

    /**
     * 批量修改系统权限的启用或禁用状态
     * 单条与批量操作统一走此入口，全部目标校验通过后统一写入，任一失败则整批回滚
     *
     * @param items 待变更状态的权限 ID 字符串列表
     * @param status 目标启用状态值
     */
    void changeStatusBatch(List<String> items, int status);
}
