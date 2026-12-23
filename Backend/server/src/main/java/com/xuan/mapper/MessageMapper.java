package com.xuan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.xuan.dto.MessageRow;
import com.xuan.entity.BlogMessage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/**
 * 留言数据访问接口 - 定义留言数据的持久化操作方法
 * 继承自 MyBatis-Plus 的 BaseMapper，提供留言树加载、可见性分页与排序统计、归属范围查询及批量审核删除操作
 */
@Mapper
public interface MessageMapper extends BaseMapper<BlogMessage> {

    /**
     * 查询目标留言的祖先和回复分支，供公开回复分页检查可见性。
     *
     * @param rootId 会话根留言 ID
     * @param parentId 待展开的父留言 ID
     * @return 目标留言的祖先和回复节点
     */
    List<BlogMessage> publicReplyBranch(@Param("rootId") long rootId, @Param("parentId") long parentId);

    /**
     * 分页查询对当前读者可见的顶层根留言节点，走 idx_message_public 索引。
     *
     * @param page 分页参数
     * @param viewer 当前登录用户 ID，匿名访问为 null
     * @return 可见根留言节点分页结果
     */
    IPage<BlogMessage> visibleRootPage(IPage<BlogMessage> page, @Param("viewer") Long viewer);

    /**
     * 批量查询指定根留言下的全部回复节点，走 idx_message_root 索引。
     *
     * @param rootIds 根留言 ID 集合
     * @return 回复节点列表
     */
    List<BlogMessage> nodesByRoots(@Param("rootIds") Collection<Long> rootIds);

    /**
     * 查询单棵留言会话树的全部节点（根节点及全部回复），用于回复分页、会话详情与删树。
     *
     * @param rootId 会话根留言 ID
     * @return 会话树节点列表
     */
    List<BlogMessage> treeNodes(@Param("rootId") long rootId);

    /**
     * 批量查询多棵留言会话树的全部节点（根节点及全部回复），供本人留言列表计算可见性。
     *
     * @param rootIds 会话根留言 ID 集合
     * @return 多棵会话树节点列表
     */
    List<BlogMessage> treeNodesByRoots(@Param("rootIds") Collection<Long> rootIds);

    /**
     * 统计指定根留言之前对当前用户可见的根留言数量，用于计算前台跳转页码。
     *
     * @param viewer 当前登录用户 ID
     * @param createTime 目标根留言创建时间
     * @param messageId 目标根留言 ID
     * @return 排在目标之前的可见根留言条数
     */
    long visibleRootRank(@Param("viewer") long viewer,
            @Param("createTime") LocalDateTime createTime,
            @Param("messageId") long messageId);

    /**
     * 根据已确认可见的留言 ID 列表查询留言详情。
     *
     * @param ids 留言 ID 列表
     * @return 留言记录列表
     */
    List<MessageRow> visibleRows(@Param("ids") List<Long> ids);

    /**
     * 按归属范围查询单条留言，本人查询传入 user，后台 ALL 查询传 null。
     *
     * @param id 留言 ID
     * @param user 留言作者用户 ID，后台查询时为 null
     * @return 留言记录，不存在或越界时返回 null
     */
    MessageRow scoped(@Param("id") long id, @Param("user") Long user);

    /**
     * 分页查询本人或后台留言列表。
     *
     * @param page 分页参数
     * @param user 留言作者用户 ID，可为空
     * @param status 审核状态，可为空
     * @param secret 是否私密，可为空
     * @param begin 开始时间，可为空
     * @param end 结束时间，可为空
     * @return 留言分页结果
     */
    IPage<MessageRow> messagePage(IPage<MessageRow> page,
            @Param("user") Long user,
            @Param("status") Integer status,
            @Param("secret") Integer secret,
            @Param("begin") LocalDateTime begin,
            @Param("end") LocalDateTime end);

    /**
     * 分页查询后台留言及直接回复标记，可只查根节点。
     *
     * @param page 分页参数
     * @param user 留言作者用户 ID，可为空
     * @param status 审核状态，可为空
     * @param secret 是否私密，可为空
     * @param begin 开始时间，可为空
     * @param end 结束时间，可为空
     * @param rootOnly 是否只查根节点
     * @return 后台留言分页结果
     */
    IPage<MessageRow> adminPage(IPage<MessageRow> page,
            @Param("user") Long user,
            @Param("status") Integer status,
            @Param("secret") Integer secret,
            @Param("begin") LocalDateTime begin,
            @Param("end") LocalDateTime end,
            @Param("rootOnly") boolean rootOnly);

    /**
     * 批量审核留言，仅更新状态发生变化的审核目标
     *
     * @param ids 待审核留言 ID 列表
     * @param status 目标审核状态
     * @return 受影响行数
     */
    int review(@Param("ids") List<Long> ids, @Param("status") int status);

    /**
     * 按主键顺序批量查询目标留言、上级节点及待删除的子回复记录
     *
     * @param ids 留言 ID 列表
     * @return 按主键顺序排列的留言记录列表
     */
    List<BlogMessage> loadBatch(@Param("ids") List<Long> ids);

    /**
     * 查询选中留言各自所属的会话根留言 ID 列表
     *
     * @param ids 留言 ID 列表
     * @return 所属会话的根留言 ID 列表
     */
    List<Long> roots(@Param("ids") List<Long> ids);
}
