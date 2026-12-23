package com.xuan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.xuan.dto.CommentRow;
import com.xuan.entity.BlogComment;
import com.xuan.entity.BlogSiteConfig;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/**
 * 文章评论数据访问接口 - 定义文章评论数据的持久化操作方法
 * 继承自 MyBatis-Plus 的 BaseMapper，提供评论树节点加载、可见性分页与排序统计、权限范围查询及批量审核删除操作
 */
@Mapper
public interface CommentMapper extends BaseMapper<BlogComment> {

    /**
     * 查询目标评论的祖先和回复分支，供公开回复分页检查可见性。
     *
     * @param article 文章 ID
     * @param rootId 会话根评论 ID
     * @param parentId 待展开的父评论 ID
     * @return 目标评论的祖先和回复节点
     */
    List<BlogComment> publicReplyBranch(@Param("article") long article, @Param("rootId") long rootId,
            @Param("parentId") long parentId);

    /**
     * 查询 comment 站点配置，调用方须处于写事务内。
     *
     * @return 评论配置记录
     */
    BlogSiteConfig loadConfig();

    /**
     * 分页查询文章下对当前读者可见的顶层根评论节点，按创建时间倒序排列。
     *
     * @param page 分页参数
     * @param article 文章 ID
     * @param viewer 当前登录用户 ID，匿名访问为 null
     * @return 可见根评论节点分页结果
     */
    IPage<BlogComment> visibleRootPage(IPage<BlogComment> page,
            @Param("article") long article,
            @Param("viewer") Long viewer);

    /**
     * 批量查询文章下指定根评论的全部回复节点，走 idx_comment_root 索引。
     *
     * @param article 文章 ID
     * @param rootIds 根评论 ID 集合
     * @return 回复节点列表
     */
    List<BlogComment> nodesByRoots(@Param("article") long article,
            @Param("rootIds") Collection<Long> rootIds);

    /**
     * 查询单棵评论会话树的全部节点（根节点及全部回复），用于回复分页、会话详情与回复校验。
     *
     * @param article 文章 ID
     * @param rootId 会话根评论 ID
     * @return 会话树节点列表
     */
    List<BlogComment> treeNodes(@Param("article") long article,
            @Param("rootId") long rootId);

    /**
     * 批量查询文章下多棵评论会话树的全部节点（根节点及全部回复），供本人评论列表计算可见性。
     *
     * @param article 文章 ID
     * @param rootIds 会话根评论 ID 集合
     * @return 多棵会话树节点列表
     */
    List<BlogComment> treeNodesByRoots(@Param("article") long article,
            @Param("rootIds") Collection<Long> rootIds);

    /**
     * 查询单棵评论会话树的全部节点。
     *
     * @param article 文章 ID
     * @param rootId 会话根评论 ID
     * @return 会话树节点列表
     */
    List<BlogComment> loadTree(@Param("article") long article,
            @Param("rootId") long rootId);

    /**
     * 统计指定根评论之前对当前用户可见的根评论数量（前台按时间倒序），用于计算跳转页码。
     *
     * @param article 文章 ID
     * @param viewer 当前登录用户 ID
     * @param createTime 目标根评论创建时间
     * @param commentId 目标根评论 ID
     * @return 排在目标之前的可见根评论条数
     */
    long visibleRootRank(@Param("article") long article,
            @Param("viewer") long viewer,
            @Param("createTime") LocalDateTime createTime,
            @Param("commentId") long commentId);

    /**
     * 根据已筛选可见的评论 ID 列表查询前台评论详情。
     *
     * @param article 文章 ID
     * @param ids 评论 ID 列表
     * @param replies true 按回复正序排列，false 按根评论倒序排列
     * @return 评论记录列表
     */
    List<CommentRow> publicRows(@Param("article") long article,
            @Param("ids") List<Long> ids,
            @Param("replies") boolean replies);

    /**
     * 分页查询本人评论列表，文章公开时返回标题与 slug。
     *
     * @param page 分页参数
     * @param article 文章 ID，可为空
     * @param user 评论作者用户 ID
     * @param status 审核状态，可为空
     * @param now 当前 UTC 时间
     * @return 评论分页结果
     */
    IPage<CommentRow> commentPage(IPage<CommentRow> page,
            @Param("article") Long article,
            @Param("user") Long user,
            @Param("status") Integer status,
            @Param("now") LocalDateTime now);

    /**
     * 分页查询后台评论列表，可只查根节点，author 限定所属文章作者范围。
     *
     * @param page 分页参数
     * @param article 文章 ID，可为空
     * @param user 评论作者用户 ID，可为空
     * @param status 审核状态，可为空
     * @param author SELF 范围文章作者 ID，ALL 范围为 null
     * @param rootOnly 是否只查根节点
     * @return 后台评论分页结果
     */
    IPage<CommentRow> adminPage(IPage<CommentRow> page,
            @Param("article") Long article,
            @Param("user") Long user,
            @Param("status") Integer status,
            @Param("author") Long author,
            @Param("rootOnly") boolean rootOnly);

    /**
     * 按权限范围查询单条评论。
     *
     * @param id 评论 ID
     * @param author SELF 范围文章作者 ID，ALL 范围为 null
     * @param user 评论作者用户 ID（本人操作时传入）
     * @return 评论记录，不存在或越界时返回 null
     */
    CommentRow scoped(@Param("id") long id,
            @Param("author") Long author,
            @Param("user") Long user);

    /**
     * 批量审核评论，仅更新状态发生变化的审核目标
     *
     * @param ids 待审核评论 ID 列表
     * @param status 目标审核状态
     * @return 受影响行数
     */
    int review(@Param("ids") List<Long> ids, @Param("status") int status);

    /**
     * 按文章作者权限范围批量定位评论记录
     *
     * @param ids 评论 ID 列表
     * @param author SELF 范围文章作者 ID，ALL 范围为 null
     * @return 权限范围内的评论记录列表
     */
    List<CommentRow> locate(@Param("ids") List<Long> ids, @Param("author") Long author);

    /**
     * 按主键顺序批量查询目标评论及其待删除的子回复记录
     *
     * @param ids 评论 ID 列表
     * @return 按主键顺序排列的评论及回复记录列表
     */
    List<CommentRow> loadBatch(@Param("ids") List<Long> ids);
}
