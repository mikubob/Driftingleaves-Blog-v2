package com.xuan.service.impl;

import com.xuan.constant.CacheConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.dto.ArticleRow;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AuthorizationProvider;
import com.xuan.mapper.ArticleLikeMapper;
import com.xuan.mapper.ArticleMapper;
import com.xuan.service.IArticleLikeService;
import com.xuan.service.IUserService;
import com.xuan.utils.SessionUtils;
import com.xuan.vo.LikeStateVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * 查询和修改文章点赞明细。
 */
@Service
@RequiredArgsConstructor
public class ArticleLikeServiceImpl implements IArticleLikeService {

    private final ArticleLikeMapper articleLikeMapper;
    private final ArticleMapper articleMapper;
    private final IUserService userService;
    private final SessionUtils sessionUtils;
    private final AuthorizationProvider authorizationProvider;
    private final ApplicationEventPublisher events;

    /**
     * 在永久删除文章的事务中清理点赞记录。
     *
     * @param articleIds 待清理的文章 ID
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void deleteByArticle(List<Long> articleIds) {
        articleLikeMapper.deleteByArticle(articleIds);
    }

    /**
     * 查询本人对公开文章的点赞状态，在同一个只读事务中检查文章和点赞记录，不要求点赞权限。
     *
     * @param article 文章 ID
     * @return 本人点赞状态及文章点赞总数
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public LikeStateVO state(long article) {
        // 1. 查询本人状态只要求会话有效和文章公开。
        long actor = requireCurrent(false);
        requirePublic(articleMapper.publicIdentity(article, LocalDateTime.now(ZoneOffset.UTC)));

        // 2. 在同一只读事务中读取本人的点赞记录。
        return articleLikeMapper.state(article, actor);
    }

    /**
     * 为文章点赞，重复请求保留原点赞时间。
     *
     * @param article 文章 ID
     * @return 操作后的点赞状态及总数
     */
    @Override
    @Transactional
    @CacheEvict(cacheNames = {CacheConstant.ARTICLES, CacheConstant.SEARCH, CacheConstant.RANKINGS}, allEntries = true)
    public LikeStateVO like(long article) {
        long actor = loadArticle(article);

        // 唯一键保证重复点赞幂等，只在写入后统计一次。
        articleLikeMapper.add(article, actor);
        return articleLikeMapper.state(article, actor);
    }

    /**
     * 取消文章点赞，没有记录时也返回未点赞状态，非公开文章拒绝操作并保留原记录。
     *
     * @param article 文章 ID
     * @return 取消后的点赞状态及总数
     */
    @Override
    @Transactional
    @CacheEvict(cacheNames = {CacheConstant.ARTICLES, CacheConstant.SEARCH, CacheConstant.RANKINGS}, allEntries = true)
    public LikeStateVO unlike(long article) {
        long actor = loadArticle(article);

        // 删除本人的记录后重新查询，未点赞时也返回当前状态。
        articleLikeMapper.remove(article, actor);
        return articleLikeMapper.state(article, actor);
    }

    /**
     * 确认点赞权限与文章公开状态。
     *
     * @param article 文章 ID
     * @return 已通过复核的当前账号 ID
     */
    private long loadArticle(long article) {
        long actor = requireCurrent(true);
        ArticleRow row = articleMapper.publicIdentity(article, LocalDateTime.now(ZoneOffset.UTC));

        requirePublic(row);
        events.publishEvent(new ArticleViewService.Detail(row.getSlug()));
        return actor;
    }

    /**
     * 检查原 Token 与启用账号，写操作还要有点赞权限。
     *
     * @param write 是否检查点赞写权限
     * @return 当前账号 ID
     */
    private long requireCurrent(boolean write) {
        long actor = userService.requireCurrent();
        sessionUtils.requireActive(sessionUtils.currentToken(), actor);
        if (write) {
            authorizationProvider.requireScope(actor, "blog:article:like");
        }
        return actor;
    }

    /**
     * 只允许对公开文章读取或修改点赞，其他状态统一返回 404。
     *
     * @param row 当前公开文章的标识
     */
    private void requirePublic(ArticleRow row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(),
                    ErrorCodeConstant.NOT_FOUND, MessageConstant.ARTICLE_NOT_FOUND);
        }
    }
}
