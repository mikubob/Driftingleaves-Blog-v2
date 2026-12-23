package com.xuan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.xuan.entity.SysMenu;
import com.xuan.mapper.AuthorizationMapper.MenuGrant;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 菜单数据访问接口 - 定义系统菜单数据的持久化操作方法
 * 继承自 MyBatis-Plus 的 BaseMapper，提供全量菜单与关联权限检索、菜单资料全量更新、状态切换及角色菜单关联清理操作
 */
@Mapper
public interface MenuMapper extends BaseMapper<SysMenu> {

    /**
     * 查询全部状态的菜单及关联权限编码，按排序值与菜单 ID 升序排列。
     *
     * @return 菜单列表
     */
    List<MenuGrant> allMenus();

    /**
     * 完整更新菜单可写字段，显式写入可空字段以支持清空。
     *
     * @param menu 待更新的菜单实体
     * @return 受影响行数
     */
    int updateMenu(@Param("menu") SysMenu menu);

    /**
     * 更新菜单状态。
     *
     * @param id 菜单 ID
     * @param status 目标状态
     * @return 受影响行数
     */
    int updateStatus(@Param("id") long id, @Param("status") int status);

    /**
     * 根据菜单 ID 清理角色菜单关联。
     *
     * @param id 菜单 ID
     */
    void deleteRoleMenus(@Param("id") long id);

}
