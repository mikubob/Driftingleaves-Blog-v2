package com.xuan.mapper;

import com.xuan.entity.SysMenu;
import lombok.Data;
import lombok.Getter;
import lombok.Setter;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

/**
 * 用户授权数据访问接口 - 定义用户角色、权限及菜单授权数据的持久化查询方法
 * 提供有效角色编码与角色 ID 检索、带数据范围的权限明细查询、启用菜单授权汇总及讨论区徽标批量查询操作
 */
@Mapper
public interface AuthorizationMapper {

    /**
     * 查询启用用户的有效角色编码列表，按字典序排列。
     *
     * @param userId 用户 ID
     * @return 有效角色编码列表
     */
    List<String> roleCodes(@Param("userId") long userId);

    /**
     * 查询用户已分配的全部角色 ID 列表（含禁用角色），按 ID 升序排列。
     *
     * @param userId 用户 ID
     * @return 角色 ID 列表
     */
    List<Long> roleIds(@Param("userId") long userId);

    /**
     * 只查询启用用户、角色和权限的授权明细，保留各角色的数据范围。
     *
     * @param userId 用户 ID
     * @return 权限与数据范围明细列表
     */
    List<Grant> grants(@Param("userId") long userId);

    /**
     * 查询启用用户通过启用角色获得的启用菜单，保留按钮和隐藏项，仅关联启用权限。
     *
     * @param userId 用户 ID
     * @return 菜单授权候选列表
     */
    List<MenuGrant> menus(@Param("userId") long userId);

    /**
     * 批量查询一组用户的讨论区作者与管理员徽标，仅统计启用用户与启用角色。
     *
     * @param userIds 用户 ID 集合
     * @return 用户徽标列表
     */
    List<DiscussionBadge> discussionBadgesByUsers(@Param("userIds") Collection<Long> userIds);

    /**
     * 讨论区用户的站点作者和管理员徽标信息
     */
    @Data
    class DiscussionBadge {

        /**
         * 用户 ID
         */
        private Long userId;

        /**
         * 是否具备站点作者徽标
         */
        private boolean siteAuthor;

        /**
         * 是否具备站点管理员徽标
         */
        private boolean siteAdmin;
    }

    /**
     * 角色权限与数据范围明细。
     */
    @Data
    class Grant {

        /**
         * 权限编码
         */
        private String permissionCode;

        /**
         * 本条角色授权对应的数据范围（ALL 或 SELF）
         */
        private String dataScope;
    }

    /**
     * 带关联权限编码的菜单记录。
     */
    @Getter
    @Setter
    class MenuGrant extends SysMenu {

        /**
         * 菜单关联的权限编码
         */
        private String permissionCode;
    }
}
