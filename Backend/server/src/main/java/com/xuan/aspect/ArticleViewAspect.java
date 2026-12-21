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

/** 在缓存切面（75）和事务（100）返回后合并阅读量，避免把增量写回文章快照。 */
@Aspect
@Component
@Order(70)
@RequiredArgsConstructor
public class ArticleViewAspect {

    private final ArticleViewService views;

    /** 详情命中和回源成功都计一次。 */
    @AfterReturning(pointcut = "execution(* com.xuan.service.IArticleService.publicDetail(..))", returning = "detail")
    public void record(ArticlePublicDetailVO detail) {
        views.record(detail);
    }

    /** 合并公开列表的阅读量。 */
    @AfterReturning(pointcut = "execution(* com.xuan.service.IArticleService.publicArticles(..))", returning = "page")
    public void merge(PageResult<ArticlePublicVO> page) {
        views.merge(page.records());
    }

    /** 本人点赞列表也展示当前阅读量。 */
    @AfterReturning(pointcut = "execution(* com.xuan.service.IArticleService.likedArticles(..))", returning = "page")
    public void liked(PageResult<LikedArticleVO> page) {
        views.merge(page.records().stream().map(LikedArticleVO::getArticle).toList());
    }
}
