package com.xuan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.xuan.dto.SubscriptionQueryDTO;
import com.xuan.entity.BlogRssSubscription;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 邮件订阅数据访问接口 - 定义博客 RSS 邮件订阅数据的持久化操作方法
 * 继承自 MyBatis-Plus 的 BaseMapper，提供用户订阅查询与条件激活、邮箱变更停用、后台分页查询及有效通知接收者分批检索操作
 */
@Mapper
public interface SubscriptionMapper extends BaseMapper<BlogRssSubscription> {

    /**
     * 根据用户 ID 查询本人订阅记录。
     *
     * @param user 用户 ID
     * @return 订阅记录，未订阅时返回 null
     */
    BlogRssSubscription byUser(@Param("user") long user);

    /**
     * 条件激活用户的邮件订阅申请，仅激活邮箱仍匹配且未被撤销或重发的申请记录
     *
     * @param user 用户 ID
     * @param id 订阅记录 ID
     * @param email 待校验的订阅邮箱
     * @param requestedAt 发起本次订阅申请的 UTC 时间
     * @param at 激活生效的 UTC 时间
     * @return 受影响行数
     */
    int activate(@Param("user") long user, @Param("id") long id, @Param("email") String email,
                 @Param("requestedAt") LocalDateTime requestedAt, @Param("at") LocalDateTime at);

    /**
     * 完整更新订阅资料，显式写入可空字段以支持清空验证和激活时间。
     *
     * @param row 待更新的订阅实体
     * @return 受影响行数
     */
    int replace(@Param("row") BlogRssSubscription row);

    /**
     * 停用与当前账号邮箱不一致的订阅。
     *
     * @param user 用户 ID
     * @param email 账号当前邮箱，可为空
     * @return 受影响行数
     */
    int retireForEmailChange(@Param("user") long user, @Param("email") String email);

    /**
     * 分页查询后台订阅列表。
     *
     * @param page 分页参数
     * @param query 查询条件
     * @param user 用户 ID，可为空
     * @return 订阅分页结果
     */
    IPage<BlogRssSubscription> subscriptionPage(IPage<BlogRssSubscription> page,
            @Param("query") SubscriptionQueryDTO query,
            @Param("user") Long user);

    /**
     * 按主键游标分批查询可接收通知的有效订阅记录（启用用户、已激活且已验证邮箱）。
     *
     * @param after 上一批最大订阅 ID
     * @return 有效订阅列表
     */
    List<BlogRssSubscription> recipients(@Param("after") long after);

    /**
     * 查询指定用户当前有效且已验证的订阅记录。
     *
     * @param user 用户 ID
     * @return 有效订阅记录，不满足条件时返回 null
     */
    BlogRssSubscription confirmed(@Param("user") long user);
}
