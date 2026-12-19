package com.xuan.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.xuan.dto.AdminArticleQueryDTO;
import com.xuan.dto.ArticleQueryDTO;
import com.xuan.dto.ArticleWriteDTO;
import com.xuan.dto.PageQueryDTO;
import com.xuan.entity.BlogArticle;
import com.xuan.result.PageResult;
import com.xuan.vo.ArchiveVO;
import com.xuan.vo.ArticleAdminDetailVO;
import com.xuan.vo.ArticleAdminVO;
import com.xuan.vo.ArticlePublicDetailVO;
import com.xuan.vo.ArticlePublicVO;
import com.xuan.vo.AuthorPublicVO;
import com.xuan.vo.HotArticleVO;
import com.xuan.vo.LikedArticleVO;

import java.util.List;

/**
 * 文章业务接口，资料、正文、标签、附件引用在同一事务中处理。
 */
public interface IArticleService extends IService<BlogArticle> {

    /**
     * 分页查询公开文章，所有筛选条件都要满足，列表和总数在同一个只读事务中查询。
     *
     * @param query 分页及筛选条件
     */
    PageResult<ArticlePublicVO> publicArticles(ArticleQueryDTO query);

    /**
     * 分页查询有公开文章的作者，先按公开文章数降序，再按作者id升序排列。
     *
     * @param query 分页及筛选条件
     */
    PageResult<AuthorPublicVO> publicAuthors(PageQueryDTO query);

    /**
     * 根据 ID 查询作者公开资料，作者没有公开文章或用户不存在时都返回 404。
     *
     * @param userId 作者账号 ID
     */
    AuthorPublicVO publicAuthor(long userId);

    /**
     * 分页查询本人点赞的文章，当前用户必须启用，按点赞时间降序排列，不返回隐藏文章。
     *
     * @param query 分页及筛选条件
     */
    PageResult<LikedArticleVO> likedArticles(PageQueryDTO query);

    /**
     * 根据 slug 查询公开文章详情，返回Markdown及阅读信息；成功后尝试记录一次阅读量。
     *
     * @param slug 文章路径标识
     */
    ArticlePublicDetailVO publicDetail(String slug);

    /**
     * 按 UTC 月份查询公开文章归档，月份降序排列，total 表示月份数量。
     *
     * @param page 页码，从 1 开始
     * @param pageSize 每页条数
     */
    PageResult<ArchiveVO> archives(int page, int pageSize);

    /**
     * 分页查询后台文章，按查询权限限制作者范围，客户端传入 authorId 也不能扩大 SELF 范围。
     *
     * @param query 分页及筛选条件
     */
    PageResult<ArticleAdminVO> adminArticles(AdminArticleQueryDTO query);

    /**
     * 根据 ID 查询文章详情，回收站文章也能查；无权查看或文章不存在都返回 404。
     *
     * @param id 文章 ID
     */
    ArticleAdminDetailVO detail(long id);

    /**
     * 创建文章草稿，作者取当前登录用户；正文或关联保存失败时，整个创建一起回滚。
     *
     * @param request 文章写入参数
     */
    ArticleAdminDetailVO create(ArticleWriteDTO request);

    /**
     * 根据 ID 更新文章，加锁后完整替换内容；已发布文章还要检查发布权限及范围。
     *
     * @param id 文章 ID
     * @param request 文章写入参数
     */
    ArticleAdminDetailVO update(long id, ArticleWriteDTO request);

    /**
     * 按累计阅读或点赞排全站、本月榜，本月用 UTC 首次发布时间筛选，不增加阅读量。
     *
     * @param period 排行时间范围
     * @param metric 排名指标
     * @param limit 返回条数上限
     */
    List<HotArticleVO> rankings(String period, String metric, int limit);

    /**
     * 批量发布或下架文章，单条也走此入口，任一失败则整批回滚。
     *
     * @param items 选中的记录 ID
     * @param status 发布或下架状态
     */
    void changeStatusBatch(List<String> items, int status);

    /**
     * 批量设置回收时间，保留正文和全部关联，任一失败则整批回滚。
     *
     * @param items 选中的记录 ID
     */
    void recycleBatch(List<String> items);

    /**
     * 批量恢复为下架状态，保留首次发布时间，任一失败则整批回滚。
     *
     * @param items 选中的记录 ID
     */
    void restoreBatch(List<String> items);

    /**
     * 在删除与永久删除权限的交集内清理评论、正文、标签关联、点赞和文件引用，保留浏览历史与文件。
     *
     * @param items 选中的记录 ID
     */
    void purgeBatch(List<String> items);

    /**
     * 删除分类时清空文章分类，保留文章修改时间。调用方须已锁定目标记录。
     *
     * @param categoryId 待删除的分类 ID
     */
    void clearCategory(long categoryId);
}
