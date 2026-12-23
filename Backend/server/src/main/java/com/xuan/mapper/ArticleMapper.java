package com.xuan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.xuan.dto.ArticleFilter;
import com.xuan.dto.ArticleRow;
import com.xuan.entity.BlogArticle;
import com.xuan.entity.BlogArticleContent;
import com.xuan.entity.BlogCategory;
import com.xuan.entity.BlogComment;
import com.xuan.entity.BlogTag;
import com.xuan.vo.ArchiveVO;
import com.xuan.vo.ArticlePublicVO.Navigation;
import com.xuan.vo.AuthorPublicVO;
import lombok.Getter;
import lombok.Setter;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigInteger;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/**
 * 文章数据访问接口 - 定义文章数据的持久化操作方法
 * 继承自 MyBatis-Plus 的 BaseMapper，提供文章分页检索、权限范围过滤、正文与标签/文件关联维护、归档排行及计数同步操作
 */
@Mapper
public interface ArticleMapper extends BaseMapper<BlogArticle> {

    /**
     * 分页查询文章列表，列表和总数使用相同筛选条件，仅搜索关键词时关联正文。
     *
     * @param page 分页参数
     * @param filter 文章筛选条件
     * @return 文章分页结果
     */
    IPage<ArticleRow> articlePage(IPage<ArticleRow> page, @Param("filter") ArticleFilter filter);

    /**
     * 分页查询有公开文章的作者列表
     *
     * @param page 分页参数
     * @param now 当前 UTC 时间
     * @return 作者公开资料分页结果
     */
    IPage<AuthorPublicVO> authorPage(IPage<AuthorPublicVO> page, @Param("now") LocalDateTime now);

    /**
     * 根据用户 ID 查询作者公开资料，无公开文章时返回 null。
     *
     * @param id 作者用户 ID
     * @param now 当前 UTC 时间
     * @return 作者公开资料
     */
    AuthorPublicVO publicAuthor(@Param("id") long id, @Param("now") LocalDateTime now);

    /**
     * 分页查询当前用户点赞的公开文章列表
     *
     * @param page 分页参数
     * @param user 用户 ID
     * @param now 当前 UTC 时间
     * @return 点赞文章分页结果
     */
    IPage<ArticleRow> likedPage(IPage<ArticleRow> page, @Param("user") long user,
            @Param("now") LocalDateTime now);

    /**
     * 查询文章下的完整评论节点。
     *
     * @param ids 文章 ID
     * @return 评论节点列表
     */
    List<BlogComment> loadComments(@Param("ids") List<Long> ids);

    /**
     * 删除回收站文章，按作者范围限制可删除的记录。
     *
     * @param ids 文章 ID
     * @param author SELF 范围作者 ID，ALL 范围为 null
     * @return 受影响行数
     */
    int deleteScoped(@Param("ids") List<Long> ids, @Param("author") Long author);

    /**
     * 按权限范围查询文章。
     *
     * @param id 文章 ID
     * @param author SELF 范围作者 ID，ALL 范围为 null
     * @return 范围内的文章记录，不存在或越界时返回 null
     */
    ArticleRow scoped(@Param("id") long id, @Param("author") Long author);

    /**
     * 根据区分大小写的 slug 查询公开文章。
     *
     * @param slug 文章 slug
     * @param now 当前 UTC 时间
     * @return 公开文章记录，非公开或不存在时返回 null
     */
    ArticleRow publicBySlug(@Param("slug") String slug, @Param("now") LocalDateTime now);

    /**
     * 按 slug 查询公开文章，供保存浏览明细使用。
     *
     * @param slug 文章路径标识
     * @param now 当前 UTC 时间
     * @return 文章 ID 和路径标识，未公开时返回 null
     */
    ArticleRow publicArticleForTracking(@Param("slug") String slug, @Param("now") LocalDateTime now);

    /**
     * 根据文章 ID 查询公开文章
     *
     * @param id 文章 ID
     * @param now 当前 UTC 时间
     * @return 公开文章记录，非公开或不存在时返回 null
     */
    ArticleRow publicById(@Param("id") long id, @Param("now") LocalDateTime now);

    /**
     * 根据文章 ID 只读取 Markdown 正文，供详情使用。
     *
     * @param id 文章 ID
     * @return 仅含 markdownContent 的记录，不存在时返回 null
     */
    BlogArticleContent content(@Param("id") long id);

    /**
     * 批量查询多篇文章的正文内容
     *
     * @param ids 文章 ID 列表
     * @return 文章正文列表
     */
    List<BlogArticleContent> contentsByIds(@Param("ids") Collection<Long> ids);

    /**
     * 根据文章 ID 查询关联的标签列表，按标签 ID 升序排列。
     *
     * @param id 文章 ID
     * @return 标签列表
     */
    List<BlogTag> tags(@Param("id") long id);

    /**
     * 批量查询多篇文章关联的标签，按文章 ID 与标签 ID 升序排列。
     *
     * @param ids 文章 ID 列表
     * @return 带文章 ID 的标签关联列表
     */
    List<ArticleTagRow> tagsByArticles(@Param("ids") Collection<Long> ids);

    /**
     * 查询文章关联的标签 ID 。
     *
     * @param ids 文章 ID 列表
     * @return 去重且升序的标签 ID
     */
    List<Long> tagIdsByArticles(@Param("ids") Collection<Long> ids);

    /**
     * 根据分类 ID 查询分类记录
     *
     * @param id 分类 ID
     * @return 分类记录，不存在时返回 null
     */
    BlogCategory category(@Param("id") long id);

    /**
     * 批量查询多个分类记录
     *
     * @param ids 分类 ID 集合
     * @return 分类列表
     */
    List<BlogCategory> categoriesByIds(@Param("ids") Collection<Long> ids);

    /**
     * 检查分类是否存在
     *
     * @param id 分类 ID
     * @return 存在的分类 ID，不存在时返回 null
     */
    Long loadCategory(@Param("id") long id);

    /**
     * 更新文章可写资料，并在 SQL 中限制操作者作者范围。
     *
     * @param article 待更新的文章实体
     * @param author SELF 范围作者 ID，ALL 范围为 null
     * @return 受影响行数
     */
    int updateArticle(@Param("article") BlogArticle article, @Param("author") Long author);

    /**
     * 批量更新文章发布或下架状态，保留首次发布时间
     *
     * @param ids 文章 ID 列表
     * @param author SELF 范围作者 ID，ALL 范围为 null
     * @param status 目标文章状态
     * @param published 首次发布时间（未发布过时写入）
     * @return 受影响行数
     */
    int updateStatus(@Param("ids") List<Long> ids, @Param("author") Long author,
            @Param("status") int status, @Param("published") LocalDateTime published);

    /**
     * 批量将文章移入回收站
     *
     * @param ids 文章 ID 列表
     * @param author SELF 范围作者 ID，ALL 范围为 null
     * @param at 移入回收站的 UTC 时间
     * @return 受影响行数
     */
    int recycle(@Param("ids") List<Long> ids, @Param("author") Long author, @Param("at") LocalDateTime at);

    /**
     * 批量将回收站文章恢复为指定下架状态
     *
     * @param ids 文章 ID 列表
     * @param author SELF 范围作者 ID，ALL 范围为 null
     * @param status 恢复后的目标状态
     * @return 受影响行数
     */
    int restore(@Param("ids") List<Long> ids, @Param("author") Long author, @Param("status") int status);

    /**
     * 清除文章的分类引用。
     *
     * @param id 待删除的分类 ID
     */
    void clearCategory(@Param("id") long id);

    /**
     * 根据文章 ID 删除正文。
     *
     * @param ids 文章 ID
     */
    void deleteContent(@Param("ids") List<Long> ids);

    /**
     * 保存或更新文章 Markdown 正文及服务端渲染的安全 HTML
     *
     * @param id 文章 ID
     * @param markdown Markdown 原文
     * @param html 清理后的安全 HTML
     */
    void saveContent(@Param("id") long id, @Param("markdown") String markdown, @Param("html") String html);

    /**
     * 清空文章的全部标签关联
     *
     * @param ids 文章 ID
     */
    void clearTags(@Param("ids") List<Long> ids);

    /**
     * 批量新增文章与标签的复合主键关联记录
     *
     * @param id 文章 ID
     * @param tags 标签 ID 集合
     * @return 受影响行数
     */
    int addTags(@Param("id") long id, @Param("tags") Collection<Long> tags);

    /**
     * 清空文章的全部站内文件引用关联
     *
     * @param id 文章 ID
     */
    void clearFiles(@Param("id") long id);

    /**
     * 批量新增文章与站内文件的复合主键关联记录
     *
     * @param id 文章 ID
     * @param files 文件 ID 集合
     */
    void addFiles(@Param("id") long id, @Param("files") Collection<Long> files);

    /**
     * 按累计阅读量同步文章阅读总数，重试同一批次不会重复计数
     *
     * @param id 文章 ID
     * @param total 累计阅读总数
     * @return 受影响行数
     */
    int syncViews(@Param("id") long id, @Param("total") BigInteger total);

    /**
     * 更新文章下全部祖先节点均可见的评论总数
     *
     * @param id 文章 ID
     * @param count 可见评论总数
     */
    void updateCommentCount(@Param("id") long id, @Param("count") long count);

    /**
     * 按 UTC 月份倒序分页查询公开文章归档
     *
     * @param page 分页参数
     * @param now 当前 UTC 时间
     * @return 归档分页结果
     */
    IPage<ArchiveVO> archives(IPage<ArchiveVO> page, @Param("now") LocalDateTime now);

    /**
     * 查询当前公开文章的上一篇或下一篇导航
     *
     * @param article 当前公开文章
     * @param earlier true 查询更早一篇，false 查询更晚一篇
     * @param now 当前 UTC 时间
     * @return 相邻文章导航，无相邻文章时返回 null
     */
    Navigation adjacent(@Param("article") BlogArticle article, @Param("earlier") boolean earlier,
            @Param("now") LocalDateTime now);

    /**
     * 查询同分类下的相关公开文章推荐（最多 6 篇，排除当前文章）
     *
     * @param article 当前公开文章
     * @param now 当前 UTC 时间
     * @return 相关文章导航列表
     */
    List<Navigation> related(@Param("article") BlogArticle article, @Param("now") LocalDateTime now);

    /**
     * 查询同分类下会推荐当前文章的公开文章 slug 列表，用于相关推荐缓存失效
     *
     * @param article 当前文章实体
     * @param now 当前 UTC 时间
     * @return 引用当前文章的相关推荐文章 slug 列表
     */
    List<String> referencingSlugs(@Param("article") BlogArticle article, @Param("now") LocalDateTime now);

    /**
     * 查询热门公开文章排行
     *
     * @param from 统计开始时间（全站排行时为 null）
     * @param until 统计结束时间（全站排行时为 null）
     * @param now 当前 UTC 时间
     * @param likes true 按点赞数排序，false 按阅读量排序
     * @param limit 返回条数上限
     * @return 热门文章列表
     */
    List<ArticleRow> rankings(@Param("from") LocalDateTime from, @Param("until") LocalDateTime until,
            @Param("now") LocalDateTime now, @Param("likes") boolean likes, @Param("limit") int limit);

    /**
     * 查询文章下全部评论的最小树节点信息，用于可见性校验。
     *
     * @param id 文章 ID
     * @return 评论节点列表
     */
    List<BlogComment> commentNodes(@Param("id") long id);

    /**
     * 批量查询返回的文章与标签关联记录
     */
    @Getter
    @Setter
    class ArticleTagRow extends BlogTag {

        /**
         * 关联的文章 ID
         */
        private Long articleId;
    }

    /**
     * 点赞前查询公开文章的基础身份信息
     *
     * @param id 文章 ID
     * @param now 当前 UTC 时间
     * @return 公开文章记录，非公开或不存在时返回 null
     */
    ArticleRow publicIdentity(@Param("id") long id, @Param("now") LocalDateTime now);

    /**
     * 按主键顺序批量查询文章记录，用于核对作者范围与批量操作前加载
     *
     * @param ids 文章 ID 列表
     * @return 按主键顺序排列的文章记录列表
     */
    List<ArticleRow> loadBatch(@Param("ids") List<Long> ids);

}
