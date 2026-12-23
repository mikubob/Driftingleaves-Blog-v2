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
 * 文章点赞服务实现类
 * 按用户和文章维护点赞状态，重复请求保持幂等，永久删除文章时清理点赞记录。
 */
@Service
@RequiredArgsConstructor
public class ArticleLikeServiceImpl implements IArticleLikeService {

    /**
     * 文章点赞数据访问接口
     */
    private final ArticleLikeMapper articleLikeMapper;

    /**
     * 文章数据访问接口，用于校验文章公开状态与路径标识
     */
    private final ArticleMapper articleMapper;

    /**
     * 用户服务接口，用于获取当前登录账号
     */
    private final IUserService userService;

    /**
     * 会话工具类，用于复核当前登录令牌状态
     */
    private final SessionUtils sessionUtils;

    /**
     * 授权提供器，用于校验用户是否具备点赞操作权限
     */
    private final AuthorizationProvider authorizationProvider;

    /**
     * 应用事件发布器，用于在事务提交后通知文章详情缓存失效
     */
    private final ApplicationEventPublisher events;

    /**
     * 按文章 ID 批量清理点赞记录
     * 必须在永久删除文章的外层事务中调用，保证与文章主数据清理保持原子性
     *
     * @param articleIds 待清理的文章 ID 列表
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void deleteByArticle(List<Long> articleIds) {
        articleLikeMapper.deleteByArticle(articleIds);
    }

    /**
     * 查询当前用户对公开文章的点赞状态
     * 在同一只读事务快照中校验文章公开性与本人点赞记录，只要求会话有效，不要求点赞写权限
     *
     * @param article 文章 ID
     * @return 本人点赞状态及文章点赞总数
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public LikeStateVO state(long article) {
        // 1. 复核当前会话有效性，并确认目标文章处于对外公开状态
        long actor = requireCurrent(false);
        requirePublic(articleMapper.publicIdentity(article, LocalDateTime.now(ZoneOffset.UTC)));

        // 2. 在同一只读事务快照中查询本人的点赞状态与文章总点赞数
        return articleLikeMapper.state(article, actor);
    }

    /**
     * 为公开文章点赞
     * 依赖数据库唯一索引保证重复点赞幂等并保留首次点赞时间，成功后清理列表、搜索与排行缓存
     *
     * @param article 文章 ID
     * @return 操作后的点赞状态及文章点赞总数
     */
    @Override
    @Transactional
    @CacheEvict(cacheNames = {CacheConstant.ARTICLES, CacheConstant.SEARCH, CacheConstant.RANKINGS}, allEntries = true)
    public LikeStateVO like(long article) {
        // 1. 校验登录会话、点赞权限及文章公开状态，并登记详情缓存失效事件
        long actor = loadArticle(article);

        // 2. 幂等写入点赞记录并返回最新点赞状态与总数
        articleLikeMapper.add(article, actor);
        return articleLikeMapper.state(article, actor);
    }

    /**
     * 取消公开文章点赞
     * 未曾点赞时直接返回未点赞状态，非公开文章拒绝操作并保留原有历史记录
     *
     * @param article 文章 ID
     * @return 取消后的点赞状态及文章点赞总数
     */
    @Override
    @Transactional
    @CacheEvict(cacheNames = {CacheConstant.ARTICLES, CacheConstant.SEARCH, CacheConstant.RANKINGS}, allEntries = true)
    public LikeStateVO unlike(long article) {
        // 1. 校验登录会话、点赞权限及文章公开状态，并登记详情缓存失效事件
        long actor = loadArticle(article);

        // 2. 删除本人点赞记录并回查最新点赞状态与总数
        articleLikeMapper.remove(article, actor);
        return articleLikeMapper.state(article, actor);
    }

    /**
     * 校验点赞写权限与文章公开状态，并发布文章详情缓存刷新事件
     *
     * @param article 文章 ID
     * @return 已通过复核的当前用户 ID
     */
    private long loadArticle(long article) {
        // 1. 校验当前用户会话及点赞写权限
        long actor = requireCurrent(true);

        // 2. 校验文章处于公开状态，并登记事务提交后的文章详情缓存失效事件
        ArticleRow row = articleMapper.publicIdentity(article, LocalDateTime.now(ZoneOffset.UTC));
        requirePublic(row);
        events.publishEvent(new ArticleViewService.Detail(row.getSlug()));
        return actor;
    }

    /**
     * 校验当前登录账号与会话令牌有效性
     * 写操作额外检查用户是否拥有文章点赞权限
     *
     * @param write 是否校验点赞写权限
     * @return 当前登录用户 ID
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
     * 确认目标文章为公开状态，非公开或不存在的文章统一返回 404
     *
     * @param row 公开文章标识信息
     */
    private void requirePublic(ArticleRow row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(),
                    ErrorCodeConstant.NOT_FOUND, MessageConstant.ARTICLE_NOT_FOUND);
        }
    }
}
