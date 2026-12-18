package com.xuan.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.xuan.dto.BatchItemDTO;
import com.xuan.dto.RoleCreateDTO;
import com.xuan.dto.RoleGrantDTO;
import com.xuan.dto.RoleQueryDTO;
import com.xuan.dto.RoleUpdateDTO;
import com.xuan.entity.SysRole;
import com.xuan.result.PageResult;
import com.xuan.vo.BatchVersionsVO;
import com.xuan.vo.RoleProfileVO;
import com.xuan.vo.RoleVO;

import java.util.List;

/**
 * 角色业务接口，每次操作检查登录、后台入口和角色操作权限。
 */
public interface IRoleService extends IService<SysRole> {

    /**
     * 分页查询角色，先检查后台入口和查询权限，再在同一个只读事务中读取，保留关联中的禁用项。
     *
     * @param query 已校验的页码、页大小、字面关键词和状态
     * @return 按角色 ID 升序的分页，不提供逐条版本
     */
    PageResult<RoleVO> listRoles(RoleQueryDTO query);

    /**
     * 根据 ID 查询角色详情，资料、权限和菜单在同一个只读事务中读取，并一起计算版本。
     *
     * @param roleId 全局目标角色 ID
     * @return 角色详情及带引号版本，不存在时在权限检查后返回 404
     */
    RoleProfileVO detail(long roleId);

    /**
     * 新增角色，初始不分配权限和菜单，唯一键冲突时全部回滚。
     *
     * @param request 已校验的创建字段，默认值由入口模型确定
     * @return 回查数据库审计时间后的角色；编码冲突回滚，不分配任何权限和菜单
     */
    RoleVO create(RoleCreateDTO request);

    /**
     * 根据 ID 更新角色，加锁后重新检查版本，再替换资料和数据范围，范围变化时撤销关联用户的会话。
     *
     * @param roleId 目标角色
     * @param request 完整资料，编码不可修改
     * @param revision 详情整体版本；缺失、格式错误和过期分别返回 428、400、412
     * @return 更新资料和版本；最后管理员保护或 Redis 失败时整笔回滚
     */
    RoleProfileVO update(long roleId, RoleUpdateDTO request, String revision);

    /**
     * 根据 ID 更新角色权限和菜单，两者一起替换；补齐上级菜单并检查实际授予的权限，保留最后一个有效管理员。
     *
     * @param roleId 目标角色
     * @param request 不重复的明确权限及菜单集合，空数组清空
     * @param revision 角色资料与授权共用的版本
     * @return 含最终祖先集合的新资料和版本；任一校验、保护或撤销失败整笔回滚
     */
    RoleProfileVO grants(long roleId, RoleGrantDTO request, String revision);

    /**
     * 批量删除角色，单条也走此入口，任一失败则整批回滚。
     *
     * @param items 待操作的角色 ID 及各自的详情版本
     */
    void deleteBatch(List<BatchItemDTO> items);

    /**
     * 批量修改状态，单条也走此入口，全部版本通过后写入。
     *
     * @param items 待操作的角色 ID 及各自的详情版本
     * @param status 目标启用状态
     * @return 按请求顺序排列的目标 ID 和新版本
     */
    BatchVersionsVO changeStatusBatch(List<BatchItemDTO> items, int status);
}
