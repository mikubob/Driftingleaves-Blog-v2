package com.xuan.service;

import com.xuan.dto.CommentAdminQueryDTO;
import com.xuan.dto.CommentCreateDTO;
import com.xuan.dto.CommentOwnQueryDTO;
import com.xuan.dto.DiscussionConversationQueryDTO;
import com.xuan.dto.DiscussionPublicQueryDTO;
import com.xuan.entity.BlogComment;
import com.xuan.result.PageResult;
import com.xuan.vo.CommentAdminVO;
import com.xuan.vo.CommentOwnVO;
import com.xuan.vo.CommentPublicVO;
import com.xuan.vo.DiscussionConversationVO;
import jakarta.servlet.http.HttpServletRequest;

import java.util.List;

/**
 * 评论业务接口，整组分页查询回复，删除时一并删除全部子回复。
 */
public interface ICommentService {

    /**
     * 分页查询公开文章的评论，保留本人待审和驳回记录，父评论及全部上级须对当前读者可见。
     *
     * @param article 文章 ID
     * @param query 分页与筛选条件
     */
    PageResult<CommentPublicVO> publicComments(long article, DiscussionPublicQueryDTO query);

    /**
     * 校验算术验证码并发表评论，验证码在开启数据库事务前完成核验。
     *
     * @param article 文章 ID
     * @param request 评论创建参数
     * @param httpRequest 当前 HTTP 请求
     */
    CommentOwnVO createWithCaptcha(long article, CommentCreateDTO request, HttpServletRequest httpRequest);

    /**
     * 发表评论，作者取当前登录用户，读取最新开关和审核配置；有效管理员免审，有效作者评论自己的文章免审。
     *
     * @param article 文章 ID
     * @param request 评论请求参数
     * @param ip 可信客户端 IP
     * @param userAgent 请求的 User-Agent
     */
    CommentOwnVO create(long article, CommentCreateDTO request, String ip, String userAgent);

    /**
     * 分页查询本人评论，只返回自己的评论，文章下架后仍能管理。
     *
     * @param query 分页与筛选条件
     */
    PageResult<CommentOwnVO> ownComments(CommentOwnQueryDTO query);

    /**
     * 根据 ID 删除本人评论及全部子回复；即使有 ALL 范围，也只能选择自己的评论。
     *
     * @param id 评论 ID
     */
    void deleteOwn(long id);

    /**
     * 永久删除文章的全部评论。调用方须在同一事务中核对永久删除权限。
     *
     * @param comments 同一事务内全部评论节点
     */
    void deleteArticleComments(List<BlogComment> comments);

    /**
     * 分页查询后台评论，默认平铺全部层级，传 parentId=0 只查根评论。SELF 只查本人文章。
     *
     * @param query 分页与筛选条件
     */
    PageResult<CommentAdminVO> adminComments(CommentAdminQueryDTO query);

    /**
     * 查询主记录及整组回复，按当前查询权限限定范围。
     *
     * @param id 评论 ID
     * @param query 回复分页条件
     */
    DiscussionConversationVO<CommentAdminVO> conversation(long id, DiscussionConversationQueryDTO query);

    /**
     * 根据 ID 查询评论详情，按评论查询权限限定范围。
     *
     * @param id 评论 ID
     */
    CommentAdminVO detail(long id);

    /**
     * 批量审核评论，单条也走此入口，任一失败则整批回滚。
     *
     * @param items 选中的记录 ID
     * @param status 目标审核状态
     */
    void reviewBatch(List<String> items, int status);

    /**
     * 批量删除评论及全部子回复，单条也走此入口，任一失败则整批回滚。
     *
     * @param ids 评论 ID 列表
     */
    void moderateBatch(List<String> ids);
}
