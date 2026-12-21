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
 * 浏览记录服务实现类，负责查询和清理浏览明细。
 * 批量删除后清除公开统计缓存，文章累计阅读量保持不变。
 */
@Service
@RequiredArgsConstructor
public class PageViewServiceImpl implements IPageViewService {

    private final PageViewMapper pageViewMapper;
    private final AdminGuard adminGuard;

    /**
     * 在删除访客的事务内清空访客 ID，保留浏览记录。
     *
     * @param visitorId 访客 ID
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void clearVisitor(long visitorId) {
        pageViewMapper.clearVisitor(visitorId);
    }

    /**
     * 在永久删除文章的事务内清空文章 ID，保留浏览记录。
     *
     * @param articleIds 文章 ID
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void clearArticle(List<Long> articleIds) {
        pageViewMapper.clearArticle(articleIds);
    }

    /**
     * 分页查询后台浏览记录。
     *
     * @param query 分页与筛选条件
     * @return 浏览记录分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<BlogPageView> listViews(PageViewQueryDTO query) {
        // 1. 检查查询权限、时间范围和页面路径。
        adminGuard.requireAll("blog:view:query");
        LocalDateTime begin = QueryTimeUtils.parse(query.getBegin());
        LocalDateTime end = QueryTimeUtils.parse(query.getEnd());
        QueryTimeUtils.requireRange(begin, end);
        if (query.getPagePath() != null && !query.getPagePath().equals(SitePathUtils.path(query.getPagePath()))) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.INVALID_PAGE_VIEW_PATH);
        }

        // 2. 解析筛选条件，分页查询浏览记录。
        Page<BlogPageView> page = new Page<>(query.getPage(), query.getPageSize());
        Long visitorId = IdUtils.parse(query.getVisitorId());
        Long userId = IdUtils.parse(query.getUserId());
        Long articleId = IdUtils.parse(query.getArticleId());
        IPage<BlogPageView> result = pageViewMapper.viewPage(page, query,
                visitorId, userId, articleId, begin, end);
        return PageResult.from(result);
    }

    /**
     * 批量删除浏览记录，核对删除数量，缺失时整批回滚。
     *
     * @param ids 浏览记录 ID 列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:view", permission = "blog:view:delete")
    @CacheEvict(cacheNames = CacheConstant.STATISTICS, allEntries = true)
    public void deleteBatch(List<String> ids) {
        List<Long> sorted = BatchUtils.ids(ids);
        adminGuard.requireAll("blog:view:delete");
        BatchUtils.requireCount(sorted, pageViewMapper.deleteByIds(sorted), MessageConstant.PAGE_VIEW_NOT_FOUND);
    }
}
