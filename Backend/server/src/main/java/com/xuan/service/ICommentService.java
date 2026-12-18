package com.xuan.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.xuan.dto.BatchItemDTO;
import com.xuan.dto.CommentAdminQueryDTO;
import com.xuan.dto.CommentCreateDTO;
import com.xuan.dto.CommentOwnQueryDTO;
import com.xuan.dto.CommentPublicQueryDTO;
import com.xuan.dto.DiscussionConversationQueryDTO;
import com.xuan.entity.BlogComment;
import com.xuan.model.CommentNode;
import com.xuan.model.ResourceVersion;
import com.xuan.result.PageResult;
import com.xuan.vo.BatchVersionsVO;
import com.xuan.vo.CommentAdminVO;
import com.xuan.vo.CommentOwnVO;
import com.xuan.vo.CommentProfileVO;
import com.xuan.vo.CommentPublicVO;
import com.xuan.vo.DiscussionConversationVO;
import jakarta.servlet.http.HttpServletRequest;

import java.util.List;

/**
 * 评论业务接口，整组分页查询回复，写入和文章状态变更使用同一把锁，删除时一并删除全部子回复。
 */
public interface ICommentService extends IService<BlogComment> {

    /**
     * 分页查询公开文章的评论，保留本人待审和驳回记录，父评论及全部上级须对当前读者可见。
     *
     * @param article 文章 ID
     * @param query 分页与筛选条件
     * @return 当前读者可见的评论页
     */
    PageResult<CommentPublicVO> publicComments(long article, CommentPublicQueryDTO query);

    /**
     * 缓存公开评论列表，由 publicComments 检查文章公开状态和全部上级评论后，通过 Spring 代理调用。
     *
     * @param article 文章 ID
     * @param query 分页与筛选条件
     * @return 匿名读者可见的评论页
     */
    PageResult<CommentPublicVO> cachedPublicComments(long article, CommentPublicQueryDTO query);

    /**
     * 校验算术验证码并发表评论，验证码在开启数据库事务前完成核验。
     *
     * @param article 文章 ID
     * @param request 评论创建参数
     * @param httpRequest 当前 HTTP 请求
     * @return 新建评论视图
     */
    CommentOwnVO createWithCaptcha(long article, CommentCreateDTO request, HttpServletRequest httpRequest);

    /**
     * 发表评论，作者取当前登录用户，加锁后读取最新开关和审核配置；有效管理员免审，有效作者评论自己的文章免审。
     *
     * @param article 文章 ID
     * @param request 评论请求参数
     * @param ip 可信客户端 IP
     * @param userAgent 请求的 User-Agent
     * @return 新发表的评论
     */
    CommentOwnVO create(long article, CommentCreateDTO request, String ip, String userAgent);

    /**
     * 分页查询本人评论，只返回自己的评论，文章下架后仍能管理。
     *
     * @param query 分页与筛选条件
     * @return 本人评论页及前台定位信息
     */
    PageResult<CommentOwnVO> ownComments(CommentOwnQueryDTO query);

    /**
     * 根据 ID 查询本人评论及版本，文章下架后仍可查询。
     *
     * @param id 评论 ID
     * @return 本人评论及其版本
     */
    ResourceVersion<CommentOwnVO> ownDetail(long id);

    /**
     * 根据 ID 删除本人评论及全部子回复，不要求版本；即使有 ALL 范围，也只能选择自己的评论。
     *
     * @param id 评论 ID
     */
    void deleteOwn(long id);

    /**
     * 永久删除文章的全部评论。调用方在同一事务中锁住文章和全部评论，并复核永久删除权限。
     *
     * @param articleId 文章 ID
     * @param lockedComments 同一事务内已锁定的全部评论节点
     */
    void deleteLockedArticleComments(long articleId, List<CommentNode> lockedComments);

    /**
     * 分页查询后台评论，默认平铺全部层级，传 parentId=0 只查根评论。SELF 只查本人文章。
     *
     * @param query 分页与筛选条件
     * @return 权限范围内的评论页
     */
    PageResult<CommentAdminVO> adminComments(CommentAdminQueryDTO query);

    /**
     * 查询主记录及整组回复，按当前查询权限限定范围。
     *
     * @param id 评论 ID
     * @param query 回复分页条件
     * @return 根评论及分页回复
     */
    DiscussionConversationVO<CommentAdminVO> conversation(long id, DiscussionConversationQueryDTO query);

    /**
     * 根据 ID 查询评论详情及版本，按评论查询权限限定范围。
     *
     * @param id 评论 ID
     * @return 评论详情及其版本
     */
    CommentProfileVO detail(long id);

    /**
     * 批量审核评论，单条也走此入口，任一失败则整批回滚。
     *
     * @param items 目标评论 ID 和对应版本
     * @param status 目标审核状态
     * @return 按请求顺序排列的审核后版本
     */
    BatchVersionsVO reviewBatch(List<BatchItemDTO> items, int status);

    /**
     * 批量删除评论及全部子回复，单条也走此入口，任一失败则整批回滚。
     *
     * @param ids 评论 ID 列表
     */
    void moderateBatch(List<String> ids);
}
