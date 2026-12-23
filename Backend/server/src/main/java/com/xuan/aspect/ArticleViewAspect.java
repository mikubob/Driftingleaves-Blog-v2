package com.xuan.aspect;

import com.xuan.result.PageResult;
import com.xuan.service.impl.ArticleViewService;
import com.xuan.vo.ArticlePublicDetailVO;
import com.xuan.vo.ArticlePublicVO;
import com.xuan.vo.LikedArticleVO;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 文章阅读量切面 - 负责在文章公开查询返回后记录阅读增量并合并实时阅读数
 * 切面优先级为 70，位于缓存切面（75）和事务切面（100）之外，确保先返回脱敏快照再叠加实时阅读增量，避免增量污染文章缓存快照。
 */
@Aspect
@Component
@Order(70)
@RequiredArgsConstructor
public class ArticleViewAspect {

    /**
     * 文章阅读量计数与合并服务
     */
    private final ArticleViewService views;

    /**
     * 文章公开详情返回后记录一次阅读并合并最新阅读数
     * 无论命中缓存还是回源数据库，只要详情查询成功即计入一次阅读。
     *
     * @param detail 返回的文章公开详情视图对象
     */
    @AfterReturning(pointcut = "execution(* com.xuan.service.IArticleService.publicDetail(..))", returning = "detail")
    public void record(ArticlePublicDetailVO detail) {
        views.record(detail);
    }

    /**
     * 文章公开列表返回后批量合并最新阅读数
     *
     * @param page 返回的公开文章分页结果
     */
    @AfterReturning(pointcut = "execution(* com.xuan.service.IArticleService.publicArticles(..))", returning = "page")
    public void merge(PageResult<ArticlePublicVO> page) {
        views.merge(page.records());
    }

    /**
     * 用户点赞文章列表返回后合并每篇文章的当前阅读数
     *
     * @param page 返回的点赞文章分页结果
     */
    @AfterReturning(pointcut = "execution(* com.xuan.service.IArticleService.likedArticles(..))", returning = "page")
    public void liked(PageResult<LikedArticleVO> page) {
        views.merge(page.records().stream().map(LikedArticleVO::getArticle).toList());
    }
}
