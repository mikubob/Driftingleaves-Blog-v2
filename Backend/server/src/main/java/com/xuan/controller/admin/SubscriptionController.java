package com.xuan.controller.admin;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.dto.BatchIdsDTO;
import com.xuan.dto.BatchStatusDTO;
import com.xuan.dto.SubscriptionQueryDTO;
import com.xuan.entity.BlogRssSubscription;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.ISubscriptionService;
import com.xuan.utils.IdUtils;
import com.xuan.vo.SubscriptionAdminVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 邮件订阅管理端前端控制器 - 提供后台 RSS 邮件订阅管理相关的 REST API 接口
 * 包含订阅分页查询、订阅详情获取、批量状态变更及批量删除等功能
 */
@Slf4j
@RestController("adminSubscriptionController")
@RequestMapping("/admin/rss-subscriptions")
@RequiredArgsConstructor
public class SubscriptionController {

    private final ISubscriptionService subscriptionService;

    /**
     * 分页查询邮件订阅列表
     * 此接口用于后台按邮箱关键词、订阅状态等条件分页检索 RSS 邮件订阅者，并转换为管理端视图返回，需具备订阅查询权限
     *
     * @param query 邮件订阅分页及条件查询参数
     * @return 封装后的后台邮件订阅分页结果
     */
    @GetMapping
    @SaCheckPermission("blog:rss:query")
    public Result<PageResult<SubscriptionAdminVO>> list(@Valid @ModelAttribute SubscriptionQueryDTO query) {
        log.info("分页查询邮件订阅列表");
        // 1. 分页查询邮件订阅实体数据
        PageResult<BlogRssSubscription> pageResult = subscriptionService.listSubscriptions(query);
        // 2. 转换为管理端视图对象并返回
        return Result.ok(pageResult.map(SubscriptionAdminVO::from));
    }

    /**
     * 根据 ID 查询订阅详情
     * 此接口用于后台获取单条邮件订阅记录的邮箱地址、验证状态及时间信息，需具备订阅查询权限
     *
     * @param id 订阅主键 ID 字符串
     * @return 封装后的后台邮件订阅详情对象
     */
    @GetMapping("/{id}")
    @SaCheckPermission("blog:rss:query")
    public Result<SubscriptionAdminVO> detail(@PathVariable String id) {
        log.info("根据 ID 查询订阅详情: id={}", id);
        return Result.ok(SubscriptionAdminVO.from(subscriptionService.detail(IdUtils.parse(id))));
    }

    /**
     * 批量修改订阅状态
     * 此接口用于后台批量调整指定邮件订阅记录的生效或退订状态，需具备订阅更新权限
     *
     * @param body 批量状态变更参数（包含订阅 ID 列表与目标状态值）
     * @return 统一成功响应，data 字段为空
     */
    @PutMapping("/batch-status")
    @SaCheckPermission("blog:rss:update")
    public Result<Void> status(@Valid @RequestBody BatchStatusDTO body) {
        log.info("批量修改订阅状态: count={}, status={}", body.getIds().size(), body.getStatus());
        subscriptionService.changeStatusBatch(body.getIds(), body.getStatus());
        return Result.ok(null);
    }

    /**
     * 批量删除订阅
     * 此接口用于后台批量移除指定的 RSS 邮件订阅记录，需具备订阅删除权限
     *
     * @param body 批量删除参数（包含待删除的订阅 ID 列表）
     * @return 统一成功响应，data 字段为空
     */
    @PostMapping("/batch-delete")
    @SaCheckPermission("blog:rss:delete")
    public Result<Void> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除订阅: count={}", body.getIds().size());
        subscriptionService.deleteBatch(body.getIds());
        return Result.ok(null);
    }
}
