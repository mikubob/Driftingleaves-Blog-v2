package com.xuan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.xuan.entity.BlogArticle;
import com.xuan.entity.BlogArticleContent;
import com.xuan.entity.BlogCategory;
import com.xuan.entity.BlogComment;
import com.xuan.entity.BlogTag;
import com.xuan.model.ArticleFilter;
import com.xuan.model.ArticleRow;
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
 * 文章数据访问接口。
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
     * 加锁查询文章下的完整评论节点，调用方须先持有文章行锁。
     *
     * @param ids 文章 ID
     * @return 评论节点列表
     */
    List<BlogComment> lockComments(@Param("ids") List<Long> ids);

    /**
     * 删除回收站文章，按作者范围限制可删除的记录。
     *
     * @param ids 文章 ID
     * @param author SELF 范围作者 ID，ALL 范围为 null
     * @return 受影响行数
     */
    int deleteScoped(@Param("ids") List<Long> ids, @Param("author") Long author);

    /**
     * 按权限范围查询文章。lock 为 true 时锁住文章行，调用方须在事务内先拿齐本次操作所需的文件和标签锁。
     *
     * @param id 文章 ID
     * @param author SELF 范围作者 ID，ALL 范围为 null
     * @param lock 是否加行锁
     * @return 范围内的文章记录，不存在或越界时返回 null
     */
    ArticleRow scoped(@Param("id") long id, @Param("author") Long author, @Param("lock") boolean lock);

    /**
     * 根据区分大小写的 slug 查询公开文章。
     *
     * @param slug 文章 slug
     * @param now 当前 UTC 时间
     * @return 公开文章记录，非公开或不存在时返回 null
     */
    ArticleRow publicBySlug(@Param("slug") String slug, @Param("now") LocalDateTime now);

    /**
     * 按 slug 共享锁定公开文章。调用方在同一事务内保存浏览明细，防止文章中途被删。
     *
     * @param slug 文章路径标识
     * @param now 当前 UTC 时间
     * @return 文章 ID 和路径标识，未公开时返回 null
     */
    ArticleRow lockPublicArticleForTracking(@Param("slug") String slug, @Param("now") LocalDateTime now);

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
     * 查询文章关联的标签 ID ，供写操作按顺序加锁。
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
     * 加共享锁检查分类是否存在
     *
     * @param id 分类 ID
     * @return 存在的分类 ID，不存在时返回 null
     */
    Long lockCategory(@Param("id") long id);

    /**
     * 更新文章可写资料，并在 SQL 中限制操作者作者范围。
     *
     * @param article 待更新的文章实体
     * @param author SELF 范围作者 ID，ALL 范围为 null
     * @return 受影响行数
     */
    int updateArticle(@Param("article") BlogArticle article, @Param("author") Long author);

    /** 批量发布或下架，保留首次发布时间。 */
    int updateStatus(@Param("ids") List<Long> ids, @Param("author") Long author,
            @Param("status") int status, @Param("published") LocalDateTime published);

    /** 批量移入回收站。 */
    int recycle(@Param("ids") List<Long> ids, @Param("author") Long author, @Param("at") LocalDateTime at);

    /** 批量恢复为下架状态。 */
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
     */
    void addTags(@Param("id") long id, @Param("tags") Collection<Long> tags);

    /**
     * 查询文章引用的全部站内文件 ID，按文件 ID 升序排列。
     *
     * @param id 文章 ID
     * @return 文件 ID 列表
     */
    List<Long> fileIds(@Param("id") long id);

    /**
     * 批量查询多篇文章引用的去重站内文件 ID，按文件 ID 升序排列。
     *
     * @param ids 文章 ID 集合
     * @return 文件 ID 列表
     */
    List<Long> fileIdsByArticles(@Param("ids") Collection<Long> ids);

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

    /** 按累计阅读量更新，重试同一批次不会重复计数。 */
    int syncViews(@Param("id") long id, @Param("total") BigInteger total);

    /** 在文章锁内保存全部祖先可见的评论数。 */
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

    /** 查询同分类中会推荐当前文章的公开详情。 */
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
     * 批量查询返回的文章与标签关联记录。
     */
    @Getter
    @Setter
    class ArticleTagRow extends BlogTag {

        private Long articleId;
    }

    /** 点赞期间共享锁保护文章，允许其他用户并发点赞。 */
    ArticleRow publicIdentity(@Param("id") long id, @Param("now") LocalDateTime now,
            @Param("lock") boolean lock);

    /** 按主键顺序锁定整批文章，锁后使用返回的作者复核范围。 */
    List<ArticleRow> lockBatch(@Param("ids") List<Long> ids);

    /** 关联加锁前确认整批文章在授权范围内。 */
    int scopedCount(@Param("ids") List<Long> ids, @Param("author") Long author);
}
