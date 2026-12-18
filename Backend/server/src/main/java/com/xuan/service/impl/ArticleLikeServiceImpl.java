package com.xuan.service.impl;

import com.xuan.constant.ArticleMessages;
import com.xuan.constant.ErrorCode;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.ArticleLikeMapper;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.IArticleLikeService;
import com.xuan.service.IUserService;
import com.xuan.session.SessionManager;
import com.xuan.vo.LikeStateVO;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * 查询和修改文章点赞明细，写入时与文章发布、下架和回收共用文章锁。
 */
@Service
@RequiredArgsConstructor
public class ArticleLikeServiceImpl implements IArticleLikeService {

    private final ArticleLikeMapper articleLikeMapper;
    private final ArticleMapper articleMapper;
    private final UserMapper userMapper;
    private final IUserService userService;
    private final SessionManager sessionManager;
    private final AuthorizationProvider authorizationProvider;

    /**
     * 在永久删除文章的事务中清理点赞记录。
     *
     * @param articleId 待清理的文章 ID
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void deleteByArticle(long articleId) {
        articleLikeMapper.deleteByArticle(articleId);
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
        requirePublic(article);

        // 2. 在同一只读事务中读取本人的点赞记录。
        return articleLikeMapper.state(article, actor);
    }

    /**
     * 为文章点赞，先锁住文章，再按文章和用户查询点赞记录；唯一键冲突时让事务失败。
     *
     * @param article 文章 ID
     * @return 操作后的点赞状态及总数
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public LikeStateVO like(long article) {
        // 1. 锁住用户和文章后复核权限与公开状态。
        long actor = lockArticle(article);

        // 2. 已点赞时跳过写入，避免重复插入。
        if (!articleLikeMapper.state(article, actor).isLiked()) {
            articleLikeMapper.add(article, actor);
        }

        return articleLikeMapper.state(article, actor);
    }

    /**
     * 取消文章点赞，没有记录时也返回未点赞状态，非公开文章拒绝操作并保留原记录。
     *
     * @param article 文章 ID
     * @return 取消后的点赞状态及总数
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public LikeStateVO unlike(long article) {
        // 1. 先锁用户和文章，非公开文章保留原点赞记录。
        long actor = lockArticle(article);

        // 2. 删除本人的记录后重新查询，未点赞时也返回当前状态。
        articleLikeMapper.remove(article, actor);
        return articleLikeMapper.state(article, actor);
    }

    /**
     * 先锁用户再锁文章，等待结束后重新确认点赞权限与文章公开状态。
     *
     * @param article 文章 ID
     * @return 已通过复核的当前账号 ID
     */
    private long lockArticle(long article) {
        // 1. 校验写权限后先锁用户，再锁文章。
        long actor = requireCurrent(true);
        userMapper.lockById(actor);
        articleMapper.scoped(article, null, true);

        // 2. 等锁期间会话、权限或文章状态可能变化，拿到锁后重新检查。
        requireCurrent(true);
        requirePublic(article);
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
        sessionManager.requireActive(sessionManager.currentToken(), actor);
        if (write) {
            authorizationProvider.requireScope(actor, "blog:article:like");
        }
        return actor;
    }

    /**
     * 只允许对公开文章读取或修改点赞，其他状态统一返回 404。
     *
     * @param article 文章 ID
     */
    private void requirePublic(long article) {
        if (articleMapper.publicById(article, LocalDateTime.now(ZoneOffset.UTC)) == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(),
                    ErrorCode.NOT_FOUND, ArticleMessages.ARTICLE_NOT_FOUND);
        }
    }
}
