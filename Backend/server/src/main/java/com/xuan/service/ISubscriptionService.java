package com.xuan.service;

import com.xuan.dto.SubscriptionQueryDTO;
import com.xuan.dto.SubscriptionWriteDTO;
import com.xuan.entity.BlogRssSubscription;
import com.xuan.result.PageResult;
import com.xuan.vo.SubscriptionVO;

import java.util.List;

/**
 * 邮件订阅服务接口 - 定义站点邮件更新订阅申请、确认退订及后台管理相关的业务操作方法
 * 涵盖本人邮箱校验、免登录票据确认与退订以及后台全量查询和批量状态维护，独立于 RSS 订阅源
 */
public interface ISubscriptionService {

    /**
     * 查询当前登录用户的邮件订阅状态
     * 仅返回归属本人的订阅配置与生效状态，尚未申请过邮件订阅时返回 null
     *
     * @return 本人邮件订阅视图，未申请订阅时返回 null
     */
    SubscriptionVO own();

    /**
     * 发起当前用户的邮件订阅申请
     * 仅允许使用当前账号已绑定邮箱，保存待验证状态后触发确认邮件投递，投递失败返回 503 并支持重发
     *
     * @param request 订阅偏好与申请参数
     * @return 待验证状态的邮件订阅视图
     */
    SubscriptionVO request(SubscriptionWriteDTO request);

    /**
     * 凭确认邮件中的一次性票据激活订阅
     * 无需用户登录，核验票据及订阅申请仍满足条件后将其状态更新为已确认生效
     *
     * @param ticket 确认邮件携带的一次性确认票据
     * @return 激活后的邮件订阅视图
     */
    SubscriptionVO confirm(String ticket);

    /**
     * 取消当前登录用户的邮件订阅
     * 若当前账号尚未订阅或已处于退订状态，保持幂等并直接返回成功
     */
    void cancelOwn();

    /**
     * 凭邮件中的退订票据取消对应订阅
     * 无需用户登录，仅影响票据绑定的单条订阅记录，重复退订保持幂等返回成功
     *
     * @param ticket 通知邮件携带的退订票据
     */
    void cancelTicket(String ticket);

    /**
     * 分页查询后台邮件订阅记录列表
     * 要求当前账号具备 ALL 查询数据范围，返回结果自动脱敏且不包含任何确认或退订票据
     *
     * @param query 后台订阅分页与筛选条件
     * @return 邮件订阅实体分页结果
     */
    PageResult<BlogRssSubscription> listSubscriptions(SubscriptionQueryDTO query);

    /**
     * 根据订阅 ID 查询后台邮件订阅详情
     * 校验 ALL 查询范围并在只读事务中读取单条订阅资料，目标不存在时返回 404
     *
     * @param id 目标订阅记录 ID
     * @return 邮件订阅实体详情
     */
    BlogRssSubscription detail(long id);

    /**
     * 批量删除后台邮件订阅记录
     * 单条与批量操作统一走此入口，在同一事务中校验并删除，任一失败则整批回滚
     *
     * @param items 待删除的订阅 ID 字符串列表
     */
    void deleteBatch(List<String> items);

    /**
     * 批量修改后台邮件订阅状态
     * 单条与批量操作统一走此入口，全部目标校验通过后统一写入，任一失败则整批回滚
     *
     * @param items 待变更状态的订阅 ID 字符串列表
     * @param status 目标订阅状态值
     */
    void changeStatusBatch(List<String> items, int status);
}
