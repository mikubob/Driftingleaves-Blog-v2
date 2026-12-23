package com.xuan.service;

import com.xuan.dto.AdminArticleQueryDTO;
import com.xuan.dto.ArticleQueryDTO;
import com.xuan.dto.ArticleWriteDTO;
import com.xuan.dto.PageQueryDTO;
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
 * 文章服务接口 - 定义文章公开阅读及后台全生命周期管理相关的业务操作方法
 * 涵盖公开查询、归档排行、草稿编辑、上下架、回收站恢复与永久清理，并在同一事务中维护正文、标签与附件引用
 */
public interface IArticleService {

    /**
     * 分页查询公开文章列表
     * 需同时满足全部筛选条件，列表数据与总数在同一只读事务中一致读取
     *
     * @param query 公开文章分页及筛选条件
     * @return 公开文章分页结果
     */
    PageResult<ArticlePublicVO> publicArticles(ArticleQueryDTO query);

    /**
     * 分页查询拥有公开文章的作者列表
     * 仅统计存在公开文章的作者，先按公开文章数量降序再按作者 ID 升序排列
     *
     * @param query 分页查询条件
     * @return 公开作者信息分页结果
     */
    PageResult<AuthorPublicVO> publicAuthors(PageQueryDTO query);

    /**
     * 根据作者账号 ID 查询公开作者资料
     * 当用户不存在或该作者名下没有公开文章时统一返回 404
     *
     * @param userId 作者账号 ID
     * @return 作者公开资料视图
     */
    AuthorPublicVO publicAuthor(long userId);

    /**
     * 分页查询当前登录用户点赞过的公开文章
     * 要求当前账号处于启用状态，按点赞时间降序排列并自动过滤非公开文章
     *
     * @param query 分页查询条件
     * @return 本人点赞的公开文章分页结果
     */
    PageResult<LikedArticleVO> likedArticles(PageQueryDTO query);

    /**
     * 根据路径标识查询公开文章详情
     * 返回 Markdown 正文与阅读元信息，查询成功后尝试累计一次文章阅读量
     *
     * @param slug 文章唯一路径标识
     * @return 公开文章详情视图
     */
    ArticlePublicDetailVO publicDetail(String slug);

    /**
     * 按 UTC 月份分页查询公开文章归档
     * 按归档月份降序排列，分页结果中的 total 表示归档月份总数
     *
     * @param page 页码，从 1 开始
     * @param pageSize 每页返回的月份数量
     * @return 按月份聚合的文章归档分页结果
     */
    PageResult<ArchiveVO> archives(int page, int pageSize);

    /**
     * 分页查询后台文章列表
     * 严格按当前用户的查询数据权限限制作者范围，客户端传入 authorId 不可突破 SELF 限制
     *
     * @param query 后台文章分页及筛选条件
     * @return 权限范围内的后台文章分页结果
     */
    PageResult<ArticleAdminVO> adminArticles(AdminArticleQueryDTO query);

    /**
     * 根据文章 ID 查询后台文章详情
     * 支持查看回收站中的文章，目标不存在或超出权限范围时统一返回 404
     *
     * @param id 目标文章 ID
     * @return 后台文章详情视图
     */
    ArticleAdminDetailVO detail(long id);

    /**
     * 创建新的文章草稿
     * 默认以当前登录用户作为作者，文章元信息、正文及关联关系任一写入失败则整体回滚
     *
     * @param request 文章创建写入参数
     * @return 创建成功后的后台文章详情视图
     */
    ArticleAdminDetailVO create(ArticleWriteDTO request);

    /**
     * 根据文章 ID 更新文章内容及关联信息
     * 完整替换正文、标签和附件引用，修改已发布文章时额外校验发布权限与数据范围
     *
     * @param id 目标文章 ID
     * @param request 文章更新写入参数
     * @return 更新后的后台文章详情视图
     */
    ArticleAdminDetailVO update(long id, ArticleWriteDTO request);

    /**
     * 查询全站或本月的文章热度排行榜
     * 支持按累计阅读量或点赞数排序，本月榜基于 UTC 首次发布时间筛选且不增加阅读量
     *
     * @param period 排行统计周期（全站或本月）
     * @param metric 排行指标（阅读量或点赞数）
     * @param limit 返回榜单条数上限
     * @return 热门文章排行列表
     */
    List<HotArticleVO> rankings(String period, String metric, int limit);

    /**
     * 批量发布或下架文章
     * 单条与批量操作统一走此入口，在同一事务中校验权限并更新状态，任一失败则整批回滚
     *
     * @param items 待变更状态的文章 ID 字符串列表
     * @param status 目标发布或下架状态值
     */
    void changeStatusBatch(List<String> items, int status);

    /**
     * 批量将文章移入回收站
     * 仅标记回收时间并保留正文及全部关联数据，任一目标校验失败则整批回滚
     *
     * @param items 待移入回收站的文章 ID 字符串列表
     */
    void recycleBatch(List<String> items);

    /**
     * 批量从回收站恢复文章
     * 恢复后文章统一置为下架状态并保留首次发布时间，任一目标校验失败则整批回滚
     *
     * @param items 待恢复的文章 ID 字符串列表
     */
    void restoreBatch(List<String> items);

    /**
     * 批量永久删除回收站中的文章
     * 在删除与永久删除权限交集内清理评论、正文、标签关联、点赞和文件引用，保留浏览历史与底层文件
     *
     * @param items 待永久删除的文章 ID 字符串列表
     */
    void purgeBatch(List<String> items);

    /**
     * 清空指定分类下所有文章的分类关联
     * 供分类删除事务内调用，将受影响文章的分类置空且不修改文章更新时间
     *
     * @param categoryId 待删除的分类 ID
     */
    void clearCategory(long categoryId);
}
