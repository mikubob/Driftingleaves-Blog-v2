package com.xuan.service;

import com.xuan.dto.MenuCreateDTO;
import com.xuan.dto.MenuUpdateDTO;
import com.xuan.vo.ManualOrderVO;
import com.xuan.vo.MenuNodeVO;
import com.xuan.vo.MenuVO;

import java.util.List;

/**
 * 菜单服务接口 - 定义后台菜单树、同级排序及菜单项增删改管理相关的业务操作方法
 * 涵盖完整菜单树查询、层级排序与批量启停，菜单全站共用且仅用于导航展示，不能替代后端接口鉴权
 */
public interface IMenuService {

    /**
     * 查询指定父菜单下同级菜单的完整手动排序列表
     * 当父菜单 ID 为空时查询全部顶级菜单，供后台按同级范围拖拽排序
     *
     * @param parentId 父菜单 ID，为空时表示查询顶级菜单范围
     * @return 同级菜单的手动排序视图列表
     */
    List<ManualOrderVO> manualOrder(Long parentId);

    /**
     * 保存指定父菜单下全部同级菜单的手动排序顺序
     * 校验传入 ID 列表与该父节点下全部同级菜单严格匹配后在同一事务中更新排序值
     *
     * @param parentId 父菜单 ID，为空时表示顶级菜单范围
     * @param orderedIds 按新顺序排列的全部同级菜单 ID 列表
     */
    void saveManualOrder(Long parentId, List<String> orderedIds);

    /**
     * 查询完整的后台菜单树结构
     * 在同一只读事务中读取全量菜单节点，保留空目录、禁用菜单、隐藏菜单及按钮并按固定规则排序
     *
     * @return 顶层菜单节点树列表
     */
    List<MenuNodeVO> tree();

    /**
     * 根据菜单 ID 查询菜单详情
     * 校验后台入口及菜单查询权限后读取完整资料，目标菜单不存在时返回 404
     *
     * @param menuId 目标菜单 ID
     * @return 菜单详情视图
     */
    MenuVO detail(long menuId);

    /**
     * 新增后台菜单节点
     * 校验字段合规性、上级菜单层级及关联权限码，创建后不自动向任何角色授予该菜单
     *
     * @param request 已完成格式校验与默认值处理的菜单创建参数
     * @return 创建成功后的菜单详情视图
     */
    MenuVO create(MenuCreateDTO request);

    /**
     * 根据菜单 ID 更新菜单资料
     * 复核身份与受影响层级后完整替换可编辑字段，不自动为角色补齐上级菜单或对应接口权限
     *
     * @param menuId 目标菜单 ID
     * @param request 菜单更新参数（不含菜单编码及审计字段）
     * @return 更新后的菜单详情视图
     */
    MenuVO update(long menuId, MenuUpdateDTO request);

    /**
     * 批量删除后台菜单节点
     * 单条与批量操作统一走此入口，校验依赖关系并在同一事务中执行，任一失败则整批回滚
     *
     * @param items 待删除的菜单 ID 字符串列表
     */
    void deleteBatch(List<String> items);

    /**
     * 批量修改菜单的启用或禁用状态
     * 单条与批量操作统一走此入口，全部目标校验通过后统一写入，任一失败则整批回滚
     *
     * @param items 待变更状态的菜单 ID 字符串列表
     * @param status 目标启用状态值
     */
    void changeStatusBatch(List<String> items, int status);
}
