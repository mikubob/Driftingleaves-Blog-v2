package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.cache.IpBlockCache;
import com.xuan.constant.CacheConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.constant.StatusConstant;
import com.xuan.dto.VisitorQueryDTO;
import com.xuan.entity.BlogVisitor;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.VisitorMapper;
import com.xuan.result.PageResult;
import com.xuan.security.AdminGuard;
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
 * 访客服务实现类，查询访问记录并管理 IP 封禁。
 * 先锁操作者再锁访客，等锁后复核权限。封禁只写限制字段，避免覆盖并发访问统计。
 * 删除访客时在同一事务中保留浏览历史，提交后再清理封禁缓存。
 */
@Service
@RequiredArgsConstructor
public class VisitorServiceImpl extends ServiceImpl<VisitorMapper, BlogVisitor> implements IVisitorService {

    private final VisitorMapper visitorMapper;
    private final AdminGuard adminGuard;
    private final IPageViewService pageViewService;
    private final IpBlockCache ipBlockCache;
    private final Clock clock;

    /**
     * 分页查询访客，并按当前 UTC 时刻整理已过期的封禁展示字段。
     *
     * @param query 分页与筛选条件
     * @return 访客资料与浏览次数分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<VisitorVO> listVisitors(VisitorQueryDTO query) {
        adminGuard.requireAll("blog:visitor:query");
        LocalDateTime at = now();
        Page<VisitorVO> page = new Page<>(query.getPage(), query.getPageSize());
        IPage<VisitorVO> result = visitorMapper.visitorPage(page, query, at);
        for (VisitorVO row : result.getRecords()) {
            normalizeRestriction(row, at);
        }
        return PageResult.from(result);
    }

    /**
     * 根据 ID 查询访客详情，已过期的封禁按正常状态返回。
     *
     * @param id 访客 ID
     * @return 访客详情
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public VisitorVO detail(long id) {
        // 1. 核对权限并查询访客记录
        adminGuard.requireAll("blog:visitor:query");
        VisitorVO row = visitorMapper.visitorDetail(id);
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.VISITOR_NOT_FOUND);
        }
        // 2. 按当前时间校正封禁状态
        LocalDateTime at = now();
        normalizeRestriction(row, at);
        return row;
    }

    /**
     * 批量删除访客，先加锁并检查全部目标，任一失败则整批回滚。
     *
     * @param items 选中的记录 ID
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:visitor", permission = "blog:visitor:delete")
    @CacheEvict(cacheNames = CacheConstant.STATISTICS, allEntries = true)
    public void deleteBatch(List<String> items) {
        // 1. 按 ID 升序锁住访客，仍有生效的 IP 封禁时禁止删除。
        List<Long> sorted = BatchUtils.ids(items);
        LocalDateTime at = now();
        List<String> affectedIps = new ArrayList<>();
        for (long item : sorted) {
            BlogVisitor row = lockVisitor(item, "delete");
            if (isRestrictionActive(row.getIsBlocked(), row.getBlockedUntil(), at)) {
                throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.RESOURCE_IN_USE, MessageConstant.UNBLOCK_IP_BEFORE_DELETE);
            }
            if (row.getBlockedIpAddress() != null) {
                affectedIps.add(row.getBlockedIpAddress());
            }
        }

        // 2. 把浏览明细中的访客 ID 置为 NULL，再删除访客，保留浏览历史。
        for (long item : sorted) {
            long id = item;
            pageViewService.clearVisitor(id);
            visitorMapper.deleteById(id);
        }

        // 3. 事务提交后清理受影响 IP 的封禁缓存。
        ipBlockCache.evictAfterCommit(affectedIps);
    }

    /**
     * 批量封禁访客 IP，先锁定并检查全部目标，再一起保存。
     *
     * @param items 选中的记录 ID
     * @param until 封禁截止时间，留空表示永久封禁
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_BLOCK, target = "blog:visitor", permission = "blog:visitor:block")
    public void blockBatch(List<String> items, String until) {
        // 1. 按 ID 升序锁定全部目标访客，提取规范化 IP 地址。
        List<Long> sorted = BatchUtils.ids(items);
        List<BlogVisitor> rows = new ArrayList<>();
        List<String> affectedIps = new ArrayList<>();
        LocalDateTime end = QueryTimeUtils.parse(until);
        LocalDateTime at = now();
        for (long item : sorted) {
            BlogVisitor row = lockVisitor(item, "block");

            // 1.1 续封时保留原封禁 IP，否则使用最近访问的 IP。
            String ip = isRestrictionActive(row.getIsBlocked(), row.getBlockedUntil(), at)
                    ? row.getBlockedIpAddress()
                    : IpUtils.normalize(row.getIpAddress());
            if (ip == null) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.VISITOR_IP_MISSING);
            }
            row.setIsBlocked(StatusConstant.VISITOR_BLOCKED);
            row.setBlockedUntil(end);
            row.setBlockedIpAddress(ip);
            rows.add(row);
            affectedIps.add(ip);
        }

        // 2. 限时封禁必须晚于本批次的检查时间，未指定截止时间表示永久封禁。
        if (end != null && !end.isAfter(at)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_BLOCK_END);
        }

        // 3. 只写封禁字段。
        for (BlogVisitor row : rows) {
            visitorMapper.restriction(row);
        }

        // 4. 提交后清理受影响 IP 的缓存。
        ipBlockCache.evictAfterCommit(affectedIps);
    }

    /**
     * 批量解除访客限制，先加锁并检查全部目标。
     *
     * @param items 选中的记录 ID
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_UNBLOCK, target = "blog:visitor", permission = "blog:visitor:unblock")
    public void unblockBatch(List<String> items) {
        // 1. 按 ID 升序锁住访客。
        List<Long> sorted = BatchUtils.ids(items);
        List<BlogVisitor> rows = new ArrayList<>();
        for (long item : sorted) {
            BlogVisitor row = lockVisitor(item, "unblock");
            rows.add(row);
        }

        // 2. 记录原封禁 IP，再清空封禁字段，已解除的记录无需重复写入。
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

        // 3. 提交后清理原封禁 IP 的缓存。
        ipBlockCache.evictAfterCommit(affectedIps);
    }

    /**
     * 依次锁定操作者和访客，等锁后复核全站权限。
     */
    private BlogVisitor lockVisitor(long item, String operation) {
        long id = item;
        BlogVisitor row = adminGuard.lockResource("blog:visitor:" + operation, true,
                () -> visitorMapper.lockById(id), MessageConstant.VISITOR_NOT_FOUND);
        return row;
    }

    /**
     * 判断封禁在指定时刻是否仍生效。
     */
    private boolean isRestrictionActive(Integer isBlocked, LocalDateTime blockedUntil, LocalDateTime at) {
        return Integer.valueOf(StatusConstant.VISITOR_BLOCKED).equals(isBlocked) && (blockedUntil == null || blockedUntil.isAfter(at));
    }

    /**
     * 限时封禁到期后按未封禁整理展示字段，避免列表和详情残留旧到期时间。
     */
    private void normalizeRestriction(VisitorVO row, LocalDateTime at) {
        if (!isRestrictionActive(row.getIsBlocked(), row.getBlockedUntil(), at)) {
            row.setIsBlocked(StatusConstant.VISITOR_NORMAL);
            row.setBlockedUntil(null);
            row.setBlockedIpAddress(null);
        }
    }

    /** 获取用于判断封禁是否到期的 UTC 时间。 */
    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }
}
