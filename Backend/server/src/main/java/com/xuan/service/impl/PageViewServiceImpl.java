package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.CacheConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.dto.PageViewQueryDTO;
import com.xuan.entity.BlogPageView;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.mapper.PageViewMapper;
import com.xuan.result.PageResult;
import com.xuan.service.IPageViewService;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.QueryTimeUtils;
import com.xuan.utils.SitePathUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 浏览记录服务实现类
 * 查询和清理浏览明细，访客或文章删除时解除关联并保留历史访问记录。
 */
@Service
@RequiredArgsConstructor
public class PageViewServiceImpl implements IPageViewService {

    /**
     * 浏览记录数据访问层，用于查询、置空关联外键及批量删除浏览记录
     */
    private final PageViewMapper pageViewMapper;

    /**
     * 后台权限守卫，用于校验浏览记录查询与删除权限
     */
    private final AdminGuard adminGuard;

    /**
     * 在删除访客的事务内清空浏览记录中的访客 ID，保留历史浏览明细
     * 必须在调用方已有事务中执行，保证与访客删除保持原子性
     *
     * @param visitorId 待清理关联的访客 ID
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void clearVisitor(long visitorId) {
        pageViewMapper.clearVisitor(visitorId);
    }

    /**
     * 在永久删除文章的事务内清空浏览记录中的文章 ID，保留历史浏览明细
     * 必须在调用方已有事务中执行，保证与文章删除保持原子性
     *
     * @param articleIds 待清理关联的文章 ID 列表
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void clearArticle(List<Long> articleIds) {
        pageViewMapper.clearArticle(articleIds);
    }

    /**
     * 分页查询后台浏览记录
     * 在只读事务内校验全站查询权限、时间范围与页面路径格式后返回分页结果
     *
     * @param query 分页与筛选条件
     * @return 浏览记录分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<BlogPageView> listViews(PageViewQueryDTO query) {
        // 1. 校验后台全量查询权限、时间区间及页面路径规范
        adminGuard.requireAll("blog:view:query");
        LocalDateTime begin = QueryTimeUtils.parse(query.getBegin());
        LocalDateTime end = QueryTimeUtils.parse(query.getEnd());
        QueryTimeUtils.requireRange(begin, end);
        if (query.getPagePath() != null && !query.getPagePath().equals(SitePathUtils.path(query.getPagePath()))) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.INVALID_PAGE_VIEW_PATH);
        }

        // 2. 解析关联 ID 筛选条件，执行分页查询并封装分页结果
        Page<BlogPageView> page = new Page<>(query.getPage(), query.getPageSize());
        Long visitorId = IdUtils.parse(query.getVisitorId());
        Long userId = IdUtils.parse(query.getUserId());
        Long articleId = IdUtils.parse(query.getArticleId());
        IPage<BlogPageView> result = pageViewMapper.viewPage(page, query,
                visitorId, userId, articleId, begin, end);
        return PageResult.from(result);
    }

    /**
     * 批量删除浏览记录并清除公开统计缓存
     * 删除前核对全量删除权限并检查实际删除数量，任一目标不存在时整批回滚，文章累计阅读量不受影响
     *
     * @param ids 待删除的浏览记录 ID 列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:view", permission = "blog:view:delete")
    @CacheEvict(cacheNames = CacheConstant.STATISTICS, allEntries = true)
    public void deleteBatch(List<String> ids) {
        // 1. 解析并去重排序待删除 ID，校验浏览记录删除权限
        List<Long> sorted = BatchUtils.ids(ids);
        adminGuard.requireAll("blog:view:delete");

        // 2. 批量删除并核对受影响行数，数量不符时抛出异常触发整批回滚
        BatchUtils.requireCount(sorted, pageViewMapper.deleteByIds(sorted), MessageConstant.PAGE_VIEW_NOT_FOUND);
    }
}
