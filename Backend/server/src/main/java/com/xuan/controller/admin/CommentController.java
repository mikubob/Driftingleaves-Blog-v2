package com.xuan.controller.admin;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.dto.BatchIdsDTO;
import com.xuan.dto.BatchStatusDTO;
import com.xuan.dto.CommentAdminQueryDTO;
import com.xuan.dto.DiscussionConversationQueryDTO;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.ICommentService;
import com.xuan.utils.IdUtils;
import com.xuan.vo.CommentAdminVO;
import com.xuan.vo.DiscussionConversationVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 文章评论管理端前端控制器 - 提供后台文章评论管理相关的 REST API 接口
 * 包含评论分页查询、整组对话检索、详情获取、批量审核及批量删除等功能
 */
@Slf4j
@RestController
@RequestMapping("/admin/comments")
@RequiredArgsConstructor
public class CommentController {

    private final ICommentService commentService;

    /**
     * 分页查询后台评论列表
     * 此接口用于后台按文章、审核状态、关键词等条件分页筛选评论记录，需具备评论查询权限
     *
     * @param query 后台评论分页及条件查询参数
     * @return 封装后的后台评论分页结果
     */
    @GetMapping
    @SaCheckPermission("blog:comment:query")
    public Result<PageResult<CommentAdminVO>> list(@Valid @ModelAttribute CommentAdminQueryDTO query) {
        log.info("分页查询后台评论列表");
        return Result.ok(commentService.adminComments(query));
    }

    /**
     * 查询评论整组对话
     * 此接口用于后台查看指定评论所属的根评论及分页子回复上下文，便于审核判别，需具备评论查询权限
     *
     * @param commentId 目标评论主键 ID 字符串
     * @param query 对话子回复分页查询参数
     * @return 封装后的评论对话上下文详情对象
     */
    @GetMapping("/{commentId}/conversation")
    @SaCheckPermission("blog:comment:query")
    public Result<DiscussionConversationVO<CommentAdminVO>> conversation(@PathVariable String commentId,
            @Valid @ModelAttribute DiscussionConversationQueryDTO query) {
        log.info("查询后台评论对话: commentId={}", commentId);
        return Result.ok(commentService.conversation(IdUtils.parse(commentId), query));
    }

    /**
     * 根据 ID 查询评论详情
     * 此接口用于后台获取单条文章评论的完整内容、审核状态及访客信息，需具备评论查询权限
     *
     * @param commentId 评论主键 ID 字符串
     * @return 封装后的后台评论详情对象
     */
    @GetMapping("/{commentId}")
    @SaCheckPermission("blog:comment:query")
    public Result<CommentAdminVO> detail(@PathVariable String commentId) {
        log.info("根据 ID 查询后台评论详情: commentId={}", commentId);
        return Result.ok(commentService.detail(IdUtils.parse(commentId)));
    }

    /**
     * 批量审核评论
     * 此接口用于后台批量更新指定评论的审核结果状态（如通过或驳回），需具备评论审核权限
     *
     * @param body 批量状态变更参数（包含评论 ID 列表与目标审核状态）
     * @return 统一成功响应，data 字段为空
     */
    @PutMapping("/batch-review")
    @SaCheckPermission("blog:comment:review")
    public Result<Void> review(@Valid @RequestBody BatchStatusDTO body) {
        log.info("批量审核评论: count={}, status={}", body.getIds().size(), body.getStatus());
        commentService.reviewBatch(body.getIds(), body.getStatus());
        return Result.ok(null);
    }

    /**
     * 批量删除评论及子回复
     * 此接口用于后台批量删除违规或无效评论及其级联子回复，需具备评论处置权限
     *
     * @param body 批量操作参数（包含待删除的评论 ID 列表）
     * @return 统一成功响应，data 字段为空
     */
    @PostMapping("/batch-delete")
    @SaCheckPermission("blog:comment:moderate")
    public Result<Void> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除评论: count={}", body.getIds().size());
        commentService.moderateBatch(body.getIds());
        return Result.ok(null);
    }
}
