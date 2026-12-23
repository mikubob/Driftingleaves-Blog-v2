package com.xuan.controller.blog;

import com.xuan.constant.ContentConstant;
import com.xuan.dto.ArticleQueryDTO;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.IArticleService;
import com.xuan.vo.ArchiveVO;
import com.xuan.vo.ArticlePublicDetailVO;
import com.xuan.vo.ArticlePublicVO;
import com.xuan.vo.HotArticleVO;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 文章前端控制器 - 提供博客端公开文章相关的 REST API 接口
 * 面向博客前台访问，提供公开文章分页检索、文章详情阅读、时间归档分页及热门文章排行查询功能
 */
@Slf4j
@RestController("publicArticleController")
@RequestMapping("/blog")
@RequiredArgsConstructor
public class ArticleController {

    private final IArticleService articleService;

    /**
     * 分页查询公开文章列表
     * 此接口用于博客前台按分类、标签、关键字或作者等条件分页检索已发布的公开文章
     *
     * @param query 文章查询参数对象，包含分页参数与多维度筛选条件
     * @return 统一响应结果，包含公开文章分页数据 {@link PageResult}（元素为 {@link ArticlePublicVO}）
     */
    @GetMapping("/articles")
    public Result<PageResult<ArticlePublicVO>> list(@Valid @ModelAttribute ArticleQueryDTO query) {
        log.info("分页查询公开文章列表");
        return Result.ok(articleService.publicArticles(query));
    }

    /**
     * 根据 slug 查询公开文章详情
     * 此接口用于博客前台通过文章唯一路径标识获取已发布文章的完整正文与关联元数据
     *
     * @param slug 文章唯一路径标识，仅允许字母、数字与连字符，最大长度 200
     * @return 统一响应结果，包含公开文章详情视图 {@link ArticlePublicDetailVO}
     */
    @GetMapping("/articles/{slug}")
    public Result<ArticlePublicDetailVO> detail(@PathVariable @Size(max = 200)
            @Pattern(regexp = "[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*") String slug) {
        log.info("根据 slug 查询公开文章详情: slug={}", slug);
        return Result.ok(articleService.publicDetail(slug));
    }

    /**
     * 分页查询文章归档
     * 此接口用于博客前台按发布时间倒序分页获取文章归档列表
     *
     * @param page 当前页码，默认 1，范围 1 至 100000
     * @param pageSize 每页条数，默认 10，范围 1 至 100
     * @return 统一响应结果，包含文章归档分页数据 {@link PageResult}（元素为 {@link ArchiveVO}）
     */
    @GetMapping("/archives")
    public Result<PageResult<ArchiveVO>> archives(@RequestParam(defaultValue = "1") @Min(1) @Max(100000) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int pageSize) {
        log.info("分页查询文章归档: page={}, pageSize={}", page, pageSize);
        return Result.ok(articleService.archives(page, pageSize));
    }

    /**
     * 查询热门文章排行
     * 此接口用于博客前台按统计周期与热度指标获取排名前列的热门公开文章列表
     *
     * @param period 统计周期（site 表示全站累计，month 表示近一月），默认 site
     * @param metric 排行指标（浏览量或点赞量），默认按浏览量排序
     * @param limit 返回条数，默认 5，范围 1 至 20
     * @return 统一响应结果，包含热门文章排行列表 {@link HotArticleVO}
     */
    @GetMapping("/article-rankings")
    public Result<List<HotArticleVO>> rankings(
            @RequestParam(defaultValue = "site") @Pattern(regexp = "site|month") String period,
            @RequestParam(defaultValue = ContentConstant.ARTICLE_RANK_VIEWS)
            @Pattern(regexp = ContentConstant.ARTICLE_RANK_VIEWS + "|" + ContentConstant.ARTICLE_RANK_LIKES) String metric,
            @RequestParam(defaultValue = "5") @Min(1) @Max(20) int limit) {
        log.info("查询热门文章排行: period={}, metric={}, limit={}", period, metric, limit);
        return Result.ok(articleService.rankings(period, metric, limit));
    }
}
