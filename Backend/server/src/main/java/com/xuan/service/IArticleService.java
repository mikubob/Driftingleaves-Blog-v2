package com.xuan.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.xuan.dto.AdminArticleQueryDTO;
import com.xuan.dto.ArticleQueryDTO;
import com.xuan.dto.ArticleWriteDTO;
import com.xuan.dto.BatchItemDTO;
import com.xuan.dto.PageQueryDTO;
import com.xuan.entity.BlogArticle;
import com.xuan.model.ArticleRow;
import com.xuan.result.PageResult;
import com.xuan.vo.ArchiveVO;
import com.xuan.vo.ArticleAdminVO;
import com.xuan.vo.ArticleProfileVO;
import com.xuan.vo.ArticlePublicDetailVO;
import com.xuan.vo.ArticlePublicVO;
import com.xuan.vo.AuthorPublicVO;
import com.xuan.vo.BatchVersionsVO;
import com.xuan.vo.HotArticleVO;
import com.xuan.vo.LikedArticleVO;

import java.util.List;

/**
 * 文章业务接口，资料、正文、标签、附件引用和版本在同一事务中处理。
 */
public interface IArticleService extends IService<BlogArticle> {

    /**
     * 分页查询公开文章，所有筛选条件都要满足，列表和总数在同一个只读事务中查询。
     *
     * @param query 分页及筛选条件
     * @return 公开文章分页结果
     */
    PageResult<ArticlePublicVO> publicArticles(ArticleQueryDTO query);

    /**
     * 缓存公开文章列表中不随互动变化的资料，由 publicArticles 在同一事务中补上当前计数。
     *
     * @param query 分页及筛选条件
     * @return 待补充实时计数的文章分页结果
     */
    PageResult<ArticlePublicVO> cachedPublicArticles(ArticleQueryDTO query);

    /**
     * 缓存公开文章详情，由 publicDetail 检查公开状态和正文后通过 Spring 代理调用。
     *
     * @param row 文章记录
     * @param markdown 文章原始 Markdown 正文
     * @return 供详情入口补充正文和计数的缓存资料
     */
    ArticlePublicDetailVO cachedPublicDetail(ArticleRow row, String markdown);

    /**
     * 分页查询有公开文章的作者，先按公开文章数降序，再按作者id升序排列。
     *
     * @param query 分页及筛选条件
     * @return 有公开文章的作者分页结果
     */
    PageResult<AuthorPublicVO> publicAuthors(PageQueryDTO query);

    /**
     * 根据 ID 查询作者公开资料，作者没有公开文章或用户不存在时都返回 404。
     *
     * @param userId 作者账号 ID
     * @return 作者的公开资料
     */
    AuthorPublicVO publicAuthor(long userId);

    /**
     * 分页查询本人点赞的文章，当前用户必须启用，按点赞时间降序排列，不返回隐藏文章。
     *
     * @param query 分页及筛选条件
     * @return 本人点赞的公开文章分页结果
     */
    PageResult<LikedArticleVO> likedArticles(PageQueryDTO query);

    /**
     * 根据 slug 查询公开文章详情，返回Markdown及阅读信息；成功增加一次阅读量，失败时阅读量也回滚。
     *
     * @param slug 文章路径标识
     * @return 公开文章详情
     */
    ArticlePublicDetailVO publicDetail(String slug);

    /**
     * 按 UTC 月份查询公开文章归档，月份降序排列，total 表示月份数量。
     *
     * @param page 页码，从 1 开始
     * @param pageSize 每页条数
     * @return 按月份分组的归档分页结果
     */
    PageResult<ArchiveVO> archives(int page, int pageSize);

    /**
     * 分页查询后台文章，按查询权限限制作者范围，客户端传入 authorId 也不能扩大 SELF 范围。
     *
     * @param query 分页及筛选条件
     * @return 授权范围内的文章分页结果
     */
    PageResult<ArticleAdminVO> adminArticles(AdminArticleQueryDTO query);

    /**
     * 根据 ID 查询文章详情及版本，回收站文章也能查；无权查看或文章不存在都返回 404。
     *
     * @param id 文章 ID
     * @return 文章详情及当前版本
     */
    ArticleProfileVO detail(long id);

    /**
     * 创建文章草稿，作者取当前登录用户；正文或关联保存失败时，整个创建一起回滚。
     *
     * @param request 文章写入参数
     * @return 创建后的文章及版本
     */
    ArticleProfileVO create(ArticleWriteDTO request);

    /**
     * 根据 ID 更新文章，加锁后完整替换内容；已发布文章还要检查发布权限及范围。
     *
     * @param id 文章 ID
     * @param request 文章写入参数
     * @param revision 客户端提交的版本
     * @return 更新后的文章及版本
     */
    ArticleProfileVO update(long id, ArticleWriteDTO request, String revision);

    /**
     * 按累计阅读或点赞排全站、本月榜，本月用 UTC 首次发布时间筛选，不增加阅读量。
     *
     * @param period 排行时间范围
     * @param metric 排名指标
     * @param limit 返回条数上限
     * @return 按热度排序的公开文章
     */
    List<HotArticleVO> rankings(String period, String metric, int limit);

    /**
     * 批量发布或下架文章，单条也走此入口，任一失败则整批回滚。
     *
     * @param items 按请求顺序提交的目标 ID 和版本
     * @param status 发布或下架状态
     * @return 按请求顺序返回的最新版本
     */
    BatchVersionsVO changeStatusBatch(List<BatchItemDTO> items, int status);

    /**
     * 批量设置回收时间，保留正文和全部关联，任一失败则整批回滚。
     *
     * @param items 按请求顺序提交的目标 ID 和版本
     */
    void recycleBatch(List<BatchItemDTO> items);

    /**
     * 批量恢复为下架状态，保留首次发布时间，任一失败则整批回滚。
     *
     * @param items 按请求顺序提交的目标 ID 和版本
     * @return 按请求顺序返回的最新版本
     */
    BatchVersionsVO restoreBatch(List<BatchItemDTO> items);

    /**
     * 在删除与永久删除权限的交集内清理评论、正文、标签关联、点赞和文件引用，保留浏览历史与文件。
     *
     * @param items 按请求顺序提交的目标 ID 和版本
     */
    void purgeBatch(List<BatchItemDTO> items);

    /**
     * 删除分类时清空文章分类，保留文章修改时间。调用方须已锁定目标记录。
     *
     * @param categoryId 待删除的分类 ID
     */
    void clearCategory(long categoryId);
}
