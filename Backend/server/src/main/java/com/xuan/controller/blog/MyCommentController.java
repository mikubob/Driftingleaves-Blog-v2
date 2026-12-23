package com.xuan.controller.blog;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.dto.CommentOwnQueryDTO;
import com.xuan.exception.BusinessException;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.ICommentService;
import com.xuan.utils.IdUtils;
import com.xuan.vo.CommentOwnVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 本人评论前端控制器 - 提供当前登录用户个人评论查询与删除相关的 REST API 接口
 * 面向博客前台个人中心，提供本人发表评论的分页浏览及级联删除本人评论与子回复功能
 */
@Slf4j
@RestController("ownCommentController")
@RequestMapping("/blog/me/comments")
@RequiredArgsConstructor
public class MyCommentController {

    private final ICommentService commentService;

    /**
     * 分页查询本人评论列表
     * 此接口用于博客前台个人中心按条件分页查看当前登录用户发表过的评论及审核状态
     *
     * @param query 本人评论查询参数对象，包含分页信息及状态等筛选条件
     * @return 统一响应结果，包含本人评论分页数据 {@link PageResult}（元素为 {@link CommentOwnVO}）
     */
    @GetMapping
    public Result<PageResult<CommentOwnVO>> list(@Valid @ModelAttribute CommentOwnQueryDTO query) {
        log.info("分页查询本人评论列表");
        return Result.ok(commentService.ownComments(query));
    }

    /**
     * 删除本人评论及其子回复
     * 此接口用于具备删除本人评论权限的用户删除自己发表的指定评论及其下级子回复，不允许携带请求体
     *
     * @param commentId 待删除的评论主键 ID 字符串
     * @param body 原始请求体内容，必须为空，否则抛出参数校验异常
     * @return 统一响应结果，删除成功时数据为 null
     */
    @DeleteMapping("/{commentId}")
    @SaCheckPermission("blog:comment:deleteOwn")
    public Result<Void> delete(@PathVariable String commentId, @RequestBody(required = false) String body) {
        log.info("删除本人评论: commentId={}", commentId);
        // 1. 校验删除请求的请求体必须为空
        if (body != null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.BODY_NOT_ALLOWED);
        }
        // 2. 解析评论 ID 并级联删除本人评论及其子回复
        commentService.deleteOwn(IdUtils.parse(commentId));
        return Result.ok(null);
    }
}
