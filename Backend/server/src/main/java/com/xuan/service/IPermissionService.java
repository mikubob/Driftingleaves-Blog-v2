package com.xuan.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.xuan.dto.PermissionCreateDTO;
import com.xuan.dto.PermissionQueryDTO;
import com.xuan.dto.PermissionUpdateDTO;
import com.xuan.entity.SysPermission;
import com.xuan.result.PageResult;
import com.xuan.vo.PermissionVO;

import java.util.List;

/**
 * 权限业务接口，权限全站共用，每次检查登录、后台入口和本次操作权限。
 */
public interface IPermissionService extends IService<SysPermission> {

    /**
     * 分页查询权限，按编码、名称、模块和状态筛选，在同一个只读事务中按 ID 升序查询。
     *
     * @param query 已校验的分页、字面关键词、模块和状态
     */
    PageResult<PermissionVO> listPermissions(PermissionQueryDTO query);

    /**
     * 检查权限后取完整字典资料，不存在返回 404。
     *
     * @param permissionId 全局权限 ID
     */
    PermissionVO detail(long permissionId);

    /**
     * 创建字典项不代表增加后端功能，也不自动授予角色，重复编码返回 409。
     *
     * @param request 已校验的创建资料及默认值
     */
    PermissionVO create(PermissionCreateDTO request);

    /**
     * 根据 ID 更新权限，加锁后替换资料，保留权限码和启用状态。
     *
     * @param permissionId 目标权限
     * @param request 全部允许字段，不接受权限码
     */
    PermissionVO update(long permissionId, PermissionUpdateDTO request);

    /**
     * 批量删除权限，单条也走此入口，任一失败则整批回滚。
     *
     * @param items 选中的记录 ID
     */
    void deleteBatch(List<String> items);

    /**
     * 批量修改状态，单条也走此入口，全部目标校验通过后写入。
     *
     * @param items 选中的记录 ID
     * @param status 目标启用状态
     */
    void changeStatusBatch(List<String> items, int status);
}
