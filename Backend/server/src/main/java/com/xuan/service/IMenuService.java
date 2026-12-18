package com.xuan.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.xuan.dto.BatchItemDTO;
import com.xuan.dto.MenuCreateDTO;
import com.xuan.dto.MenuUpdateDTO;
import com.xuan.entity.SysMenu;
import com.xuan.model.ManualOrderRow;
import com.xuan.model.ResourceVersion;
import com.xuan.vo.BatchVersionsVO;
import com.xuan.vo.MenuNodeVO;
import com.xuan.vo.MenuProfileVO;
import com.xuan.vo.MenuVO;

import java.util.List;

/**
 * 菜单业务接口，菜单全站共用，检查登录、后台入口和操作权限，菜单授权不能代替接口授权。
 */
public interface IMenuService extends IService<SysMenu> {

    /**
     * 查询同一范围内的完整顺序和版本。
     *
     * @param parentId 父菜单 ID，为空时表示顶级菜单
     * @return 完整同级菜单列表及排序版本
     */
    ResourceVersion<List<ManualOrderRow>> manualOrder(Long parentId);

    /**
     * 保存手动排序。
     *
     * @param parentId 父菜单 ID，为空时表示顶级菜单
     * @param orderedIds 按新顺序排列的全部同级菜单 ID
     * @param revision 同级菜单排序版本
     */
    void saveManualOrder(Long parentId, List<String> orderedIds, String revision);

    /**
     * 查询完整后台菜单树，在同一个只读事务中读取，保留空目录、禁用菜单、隐藏菜单和按钮，每层按固定顺序排列。
     *
     * @return 全状态菜单，保留空目录、隐藏及按钮，逐层按排序值和 ID 升序
     */
    List<MenuNodeVO> tree();

    /**
     * 检查权限后取菜单详情和版本，不存在返回 404。
     *
     * @param menuId 目标菜单
     * @return 详情与带引号版本；不存在返回 404
     */
    MenuProfileVO detail(long menuId);

    /**
     * 新增菜单，拿到结构锁后检查字段、上级菜单和访问权限，不自动给角色授权。
     *
     * @param request 已经格式校验和默认值处理的创建字段
     * @return 回查数据库审计时间的菜单；校验或唯一冲突整笔回滚
     */
    MenuVO create(MenuCreateDTO request);

    /**
     * 根据 ID 更新菜单，拿到结构锁后重新检查身份、版本和受影响的菜单，再完整替换资料；不自动补齐角色的上级菜单或权限。
     *
     * @param menuId 目标菜单
     * @param request 全部允许修改的字段，编码和审计字段不可输入
     * @param revision 单个带引号版本；缺失 428、格式错误 400、过期 412
     * @return 新详情及版本；不补角色祖先或新门禁权限，不撤销会话，失败整笔回滚
     */
    MenuProfileVO update(long menuId, MenuUpdateDTO request, String revision);

    /**
     * 批量删除菜单，单条也走此入口，任一失败则整批回滚。
     *
     * @param items 待操作的菜单 ID 及各自的详情版本
     */
    void deleteBatch(List<BatchItemDTO> items);

    /**
     * 批量修改状态，单条也走此入口，全部版本通过后写入。
     *
     * @param items 待操作的菜单 ID 及各自的详情版本
     * @param status 目标启用状态
     * @return 按请求顺序排列的目标 ID 和新版本
     */
    BatchVersionsVO changeStatusBatch(List<BatchItemDTO> items, int status);
}
