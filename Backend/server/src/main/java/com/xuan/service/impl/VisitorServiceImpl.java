package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.CacheConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.constant.StatusConstant;
import com.xuan.dto.VisitorQueryDTO;
import com.xuan.entity.BlogVisitor;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.mapper.VisitorMapper;
import com.xuan.result.PageResult;
import com.xuan.service.IPageViewService;
import com.xuan.service.IVisitorService;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.IpUtils;
import com.xuan.utils.QueryTimeUtils;
import com.xuan.vo.VisitorVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/**
 * 访客服务实现类
 * 查询访客并管理 IP 封禁，事务提交后清除受影响地址的封禁缓存。
 */
@Service
@RequiredArgsConstructor
public class VisitorServiceImpl implements IVisitorService {

    /**
     * 访客数据访问层
     */
    private final VisitorMapper visitorMapper;

    /**
     * 后台访问与数据范围守卫
     */
    private final AdminGuard adminGuard;

    /**
     * 页面浏览明细服务（删除访客时解除浏览明细引用）
     */
    private final IPageViewService pageViewService;

    /**
     * IP 封禁缓存服务（事务提交后失效受影响 IP 缓存）
     */
    private final IpBlockService ipBlockService;

    /**
     * 系统时钟（统一按 UTC 时刻判断限时封禁是否过期）
     */
    private final Clock clock;

    /**
     * 分页查询后台访客列表
     * 在只读事务内按统一 UTC 时刻查询，并将已过期的限时封禁整理为正常展示状态。
     *
     * @param query 分页与筛选条件
     * @return 访客分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<VisitorVO> listVisitors(VisitorQueryDTO query) {
        // 1. 校验全站访客查询权限并固定本次查询的 UTC 判定时刻
        adminGuard.requireAll("blog:visitor:query");
        LocalDateTime at = now();

        // 2. 分页查询访客列表并规整已过期的封禁展示字段
        Page<VisitorVO> page = new Page<>(query.getPage(), query.getPageSize());
        IPage<VisitorVO> result = visitorMapper.visitorPage(page, query, at);
        for (VisitorVO row : result.getRecords()) {
            normalizeRestriction(row, at);
        }
        return PageResult.from(result);
    }

    /**
     * 根据 ID 查询访客详情
     * 若访客记录上的限时封禁已过期，按正常未封禁状态整理后返回。
     *
     * @param id 访客 ID
     * @return 访客详情视图，不存在时抛出 404 业务异常
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public VisitorVO detail(long id) {
        // 1. 校验全站访客查询权限并加载目标详情
        adminGuard.requireAll("blog:visitor:query");
        VisitorVO row = visitorMapper.visitorDetail(id);
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.VISITOR_NOT_FOUND);
        }

        // 2. 按当前 UTC 时刻规整已过期的封禁展示字段
        LocalDateTime at = now();
        normalizeRestriction(row, at);
        return row;
    }

    /**
     * 批量删除访客记录
     * 先检查全部目标（处于生效封禁期的访客禁止直接删除），解除浏览明细外键引用后删除访客并失效封禁缓存。
     *
     * @param items 选中的访客 ID 字符串列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:visitor", permission = "blog:visitor:delete")
    @CacheEvict(cacheNames = CacheConstant.STATISTICS, allEntries = true)
    public void deleteBatch(List<String> items) {
        // 1. 解析目标 ID、校验全站删除权限，并逐一检查是否存在生效中的封禁记录
        List<Long> sorted = BatchUtils.ids(items);
        LocalDateTime at = now();
        List<String> affectedIps = new ArrayList<>();
        for (BlogVisitor row : visitors(sorted, "delete")) {
            if (isRestrictionActive(row.getIsBlocked(), row.getBlockedUntil(), at)) {
                throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.RESOURCE_IN_USE, MessageConstant.UNBLOCK_IP_BEFORE_DELETE);
            }
            if (row.getBlockedIpAddress() != null) {
                affectedIps.add(row.getBlockedIpAddress());
            }
        }

        // 2. 将浏览明细中的访客 ID 置空以保留访问历史，再删除访客记录
        for (long id : sorted) {
            pageViewService.clearVisitor(id);
            visitorMapper.deleteById(id);
        }

        // 3. 注册事务提交后的 IP 封禁缓存清理任务
        ipBlockService.evictAfterCommit(affectedIps);
    }

    /**
     * 批量封禁访客 IP
     * 先核实整批目标与封禁截止时间，续封时沿用原封禁 IP，新封时取最近规范化 IP，提交后清理缓存。
     *
     * @param items 选中的访客 ID 字符串列表
     * @param until 限时封禁截止时间（UTC 字符串），传空表示永久封禁
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_BLOCK, target = "blog:visitor", permission = "blog:visitor:block")
    public void blockBatch(List<String> items, String until) {
        // 1. 解析目标 ID、校验封禁权限并批量加载访客记录
        List<Long> sorted = BatchUtils.ids(items);
        List<BlogVisitor> rows = visitors(sorted, "block");
        List<String> affectedIps = new ArrayList<>();
        LocalDateTime end = QueryTimeUtils.parse(until);
        LocalDateTime at = now();

        // 2. 逐条确定待封禁 IP 并设置封禁状态（续封保留原封禁 IP，否则取最近访问 IP）
        for (BlogVisitor row : rows) {
            String ip = isRestrictionActive(row.getIsBlocked(), row.getBlockedUntil(), at)
                    ? row.getBlockedIpAddress()
                    : IpUtils.normalize(row.getIpAddress());
            if (ip == null) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.VISITOR_IP_MISSING);
            }
            row.setIsBlocked(StatusConstant.VISITOR_BLOCKED);
            row.setBlockedUntil(end);
            row.setBlockedIpAddress(ip);
            affectedIps.add(ip);
        }

        // 3. 限时封禁的截止时间必须晚于本批次判定时刻，未指定表示永久封禁
        if (end != null && !end.isAfter(at)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_BLOCK_END);
        }

        // 4. 批量写回封禁相关字段
        for (BlogVisitor row : rows) {
            visitorMapper.restriction(row);
        }

        // 5. 注册事务提交后的 IP 封禁缓存清理任务
        ipBlockService.evictAfterCommit(affectedIps);
    }

    /**
     * 批量解除访客 IP 封禁
     * 先校验全站解封权限与全部目标存在性，仅对标记为封禁的记录清空封禁字段并清理对应 IP 缓存。
     *
     * @param items 选中的访客 ID 字符串列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_UNBLOCK, target = "blog:visitor", permission = "blog:visitor:unblock")
    public void unblockBatch(List<String> items) {
        // 1. 校验解封权限并批量加载目标访客记录
        List<BlogVisitor> rows = visitors(BatchUtils.ids(items), "unblock");

        // 2. 记录原封禁 IP 并清空封禁字段，原本未封禁的记录跳过写入
        List<String> affectedIps = new ArrayList<>();
        for (BlogVisitor row : rows) {
            if (Integer.valueOf(StatusConstant.VISITOR_BLOCKED).equals(row.getIsBlocked())) {
                if (row.getBlockedIpAddress() != null) {
                    affectedIps.add(row.getBlockedIpAddress());
                }
                row.setIsBlocked(StatusConstant.VISITOR_NORMAL);
                row.setBlockedUntil(null);
                row.setBlockedIpAddress(null);
                visitorMapper.restriction(row);
            }
        }

        // 3. 注册事务提交后的原封禁 IP 缓存清理任务
        ipBlockService.evictAfterCommit(affectedIps);
    }

    /**
     * 校验全站访客管理权限并批量加载目标记录
     * 若存在任意不存在的访客 ID，直接抛出 404 异常。
     *
     * @param ids 规范化后的访客 ID 列表
     * @param operation 操作权限后缀（delete / block / unblock）
     * @return 全部确认存在的访客实体列表
     */
    private List<BlogVisitor> visitors(List<Long> ids, String operation) {
        adminGuard.requireAll("blog:visitor:" + operation);
        List<BlogVisitor> rows = visitorMapper.selectByIds(ids);
        BatchUtils.requireCount(ids, rows.size(), MessageConstant.VISITOR_NOT_FOUND);
        return rows;
    }

    /**
     * 判断访客的封禁状态在指定 UTC 时刻是否仍然生效
     * 永久封禁（截止时间为 null）或截止时间晚于判定时刻均视为生效中。
     *
     * @param isBlocked 封禁状态标记
     * @param blockedUntil 封禁截止时间，可为 null
     * @param at 当前 UTC 判定时刻
     * @return 封禁仍生效返回 true，否则返回 false
     */
    private boolean isRestrictionActive(Integer isBlocked, LocalDateTime blockedUntil, LocalDateTime at) {
        return Integer.valueOf(StatusConstant.VISITOR_BLOCKED).equals(isBlocked) && (blockedUntil == null || blockedUntil.isAfter(at));
    }

    /**
     * 规整访客视图中的封禁展示字段
     * 当限时封禁已过期时重置为正常状态，避免列表和详情中残留已失效的封禁 IP 与到期时间。
     *
     * @param row 访客展示视图
     * @param at 当前 UTC 判定时刻
     */
    private void normalizeRestriction(VisitorVO row, LocalDateTime at) {
        if (!isRestrictionActive(row.getIsBlocked(), row.getBlockedUntil(), at)) {
            row.setIsBlocked(StatusConstant.VISITOR_NORMAL);
            row.setBlockedUntil(null);
            row.setBlockedIpAddress(null);
        }
    }

    /**
     * 获取当前 UTC 时间戳
     * 用于统一判定限时封禁是否已到期。
     *
     * @return 当前 UTC 本地日期时间
     */
    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }
}
