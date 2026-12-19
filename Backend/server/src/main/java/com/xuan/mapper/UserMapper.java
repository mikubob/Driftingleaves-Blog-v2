package com.xuan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.xuan.dto.AdminUserQueryDTO;
import com.xuan.entity.SysRole;
import com.xuan.entity.SysUser;
import com.xuan.vo.UserRoleVO;
import lombok.Getter;
import lombok.Setter;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

/**
 * 用户数据访问接口。
 */
@Mapper
public interface UserMapper extends BaseMapper<SysUser> {

    /**
     * 发生唯一键冲突后，检查用户名和邮箱冲突的字段名，修改时排除当前用户。
     *
     * @param user 待校验的用户资料
     * @return 冲突字段名列表（username 或 email）
     */
    List<String> findIdentityConflicts(@Param("user") SysUser user);

    /**
     * 分页查询后台用户列表，按创建时间与用户 ID 倒序排列。
     *
     * @param page 分页参数
     * @param query 字面关键词和状态筛选条件
     * @param roleId 角色 ID 筛选，包含禁用角色，为空时不限角色
     * @return 用户分页结果
     */
    IPage<SysUser> adminPage(IPage<SysUser> page,
            @Param("query") AdminUserQueryDTO query,
            @Param("roleId") Long roleId);

    /**
     * 查询用户已分配的全部角色（含禁用角色），按角色 ID 升序排列。
     *
     * @param userId 用户 ID
     * @return 角色列表
     */
    List<UserRoleVO> assignedRoles(@Param("userId") long userId);

    /**
     * 批量查询多个用户已分配的全部角色（含禁用角色），按用户 ID 与角色 ID 升序排列。
     *
     * @param userIds 用户 ID 集合
     * @return 带用户 ID 的角色列表
     */
    List<UserRoleRow> assignedRolesByUsers(@Param("userIds") Collection<Long> userIds);

    /**
     * 使用 FOR UPDATE 锁定初始化管理员角色行（role_id = 1），用于串行保护最后一个有效管理员。
     *
     * @return 锁定的角色 ID，缺失时返回 null
     */
    Long lockAdminGuard();

    /**
     * 按角色 ID 升序使用 FOR UPDATE 锁定候选角色，包含禁用项。
     *
     * @param roleIds 角色 ID 列表
     * @return 存在的角色列表
     */
    List<SysRole> lockRoles(@Param("roleIds") List<Long> roleIds);

    /**
     * 完整更新后台用户资料，显式写入可空字段以支持清空。
     *
     * @param user 待更新的用户实体
     * @return 受影响行数
     */
    int updateAdmin(@Param("user") SysUser user);

    /**
     * 更新用户启用状态。
     *
     * @param ids 用户 ID
     * @param status 目标启用状态
     * @return 受影响行数
     */
    int updateStatus(@Param("ids") List<Long> ids, @Param("status") int status);

    /**
     * 检查用户是否存在文章、文件、评论或留言等内容引用。
     *
     * @param ids 用户 ID
     * @return 是否存在引用
     */
    boolean hasContentReferences(@Param("ids") List<Long> ids);

    /**
     * 清空指定用户的全部角色关联。
     *
     * @param ids 用户 ID
     * @return 删除行数
     */
    int deleteRoles(@Param("ids") List<Long> ids);

    /**
     * 批量插入用户与角色的复合主键关联。
     *
     * @param userId 用户 ID
     * @param roleIds 角色 ID 列表
     * @return 插入行数
     */
    int insertRoles(@Param("userId") long userId, @Param("roleIds") List<Long> roleIds);

    /**
     * 持保护锁统计启用管理员。固定 admin 角色须启用、范围为 ALL 且具备全部指定的启用权限。
     *
     * @param permissions 有效管理员必须具备的全部权限编码列表
     * @return 有效管理员人数
     */
    long effectiveAdminCount(@Param("permissions") List<String> permissions);

    /** 不加锁读取登录账号及密码哈希，供锁前校验。 */
    SysUser loginCredentials(@Param("username") String username);

    /**
     * 按用户名使用 FOR UPDATE 查询并锁定用户记录，调用方须处于写事务内。
     *
     * @param username 用户名
     * @return 锁定的用户实体，不存在时返回 null
     */
    SysUser lockByUsername(@Param("username") String username);

    /**
     * 按邮箱使用 FOR UPDATE 查询并锁定用户记录，调用方须处于写事务内。
     *
     * @param email 邮箱地址
     * @return 锁定的用户实体，不存在时返回 null
     */
    SysUser lockByEmail(@Param("email") String email);

    /**
     * 按用户 ID 使用 FOR UPDATE 查询并锁定用户记录，调用方须处于写事务内。
     *
     * @param userId 用户 ID
     * @return 锁定的用户实体，不存在时返回 null
     */
    SysUser lockById(@Param("userId") long userId);

    /**
     * 更新本人允许修改的资料字段，显式写入可空字段以支持清空。
     *
     * @param user 待更新的用户资料实体
     * @return 受影响行数
     */
    int updateProfile(@Param("user") SysUser user);

    /**
     * 更新用户密码哈希，传入 null 时清除本站密码。
     *
     * @param userId 用户 ID
     * @param hash BCrypt 密码哈希，清除密码时为 null
     * @return 受影响行数
     */
    int updatePassword(@Param("userId") long userId, @Param("hash") String hash);

    /**
     * 更新用户最近登录时间、IP 与归属地。
     *
     * @param userId 用户 ID
     * @param ip 可信客户端 IP
     * @param location 归属地描述
     * @return 受影响行数
     */
    int updateLastLogin(@Param("userId") long userId,
            @Param("ip") String ip,
            @Param("location") String location);

    /**
     * 为新注册用户分配启用状态的 member 角色。
     *
     * @param userId 用户 ID
     * @return 插入行数（成功为 1，member 角色不可用时为 0）
     */
    int assignMember(@Param("userId") long userId);

    /**
     * 批量查询返回的用户与角色关联记录。
     */
    @Getter
    @Setter
    class UserRoleRow extends UserRoleVO {

        private Long userId;
    }

    /**
     * 使用 FOR SHARE 锁定存在的用户，防止写入引用期间账号被删除。
     *
     * @param id 用户 ID
     * @return 已锁定的用户 ID，不存在时返回 null
     */
    Long lockSharedById(@Param("id") long id);

    /**
     * 根据用户 ID 删除第三方账号绑定。
     *
     * @param ids 用户 ID
     */
    void deleteOAuthBindings(@Param("ids") List<Long> ids);

    /**
     * 根据用户 ID 删除点赞。
     *
     * @param ids 用户 ID
     */
    void deleteArticleLikes(@Param("ids") List<Long> ids);

    /**
     * 根据用户 ID 删除友链申请额度。
     *
     * @param ids 用户 ID
     */
    void deleteLinkQuota(@Param("ids") List<Long> ids);

    /**
     * 根据用户 ID 删除订阅。
     *
     * @param ids 用户 ID
     */
    void deleteSubscription(@Param("ids") List<Long> ids);

    /**
     * 保留友链并清除申请人引用。
     *
     * @param ids 用户 ID
     */
    void clearLinkApplicant(@Param("ids") List<Long> ids);

    /**
     * 保留浏览明细并清除用户引用。
     *
     * @param ids 用户 ID
     */
    void clearPageViewUser(@Param("ids") List<Long> ids);

    /**
     * 保留操作日志并清除用户引用。
     *
     * @param ids 用户 ID
     */
    void clearAuditUser(@Param("ids") List<Long> ids);

    /** 按主键升序锁住操作者和目标账号。 */
    List<SysUser> lockUsers(@Param("ids") List<Long> ids);
}
