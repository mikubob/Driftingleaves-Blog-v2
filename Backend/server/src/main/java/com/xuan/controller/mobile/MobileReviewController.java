package com.xuan.controller.mobile;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.constant.HttpConstants;
import com.xuan.dto.BatchItemDTO;
import com.xuan.dto.BatchStatusDTO;
import com.xuan.dto.DiscussionConversationQueryDTO;
import com.xuan.dto.MessageEditDTO;
import com.xuan.model.ResourceVersion;
import com.xuan.result.Result;
import com.xuan.service.ICommentService;
import com.xuan.service.IMessageService;
import com.xuan.service.mobile.IMobileReviewService;
import com.xuan.service.mobile.IMobileReviewService.QueuePage;
import com.xuan.utils.IdUtils;
import com.xuan.vo.BatchVersionsVO;
import com.xuan.vo.CommentAdminVO;
import com.xuan.vo.CommentProfileVO;
import com.xuan.vo.DiscussionConversationVO;
import com.xuan.vo.MessagePrivateVO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 读取手机审核队列和对话，处理评论与留言。 */
@RestController
@RequestMapping("/mobile-admin/review")
@RequiredArgsConstructor
public class MobileReviewController {

    private final IMobileReviewService mobileReviewService;
    private final ICommentService commentService;
    private final IMessageService messageService;

    /** 分页查询待审评论。 */
    @GetMapping("/comments")
    public Result<QueuePage> comments(
            @RequestParam(defaultValue = "1") @Min(1) @Max(100000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int pageSize) {
        return Result.ok(mobileReviewService.comments(page, pageSize));
    }

    /** 分页查询待审留言，私密留言只显示标记。 */
    @GetMapping("/messages")
    public Result<QueuePage> messages(
            @RequestParam(defaultValue = "1") @Min(1) @Max(100000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int pageSize) {
        return Result.ok(mobileReviewService.messages(page, pageSize));
    }

    /** 查询当前评论和该条版本。 */
    @GetMapping("/comments/{id}")
    public ResponseEntity<Result<CommentAdminVO>> comment(@PathVariable String id) {
        CommentProfileVO profile = commentService.detail(IdUtils.parse(id));
        return ResponseEntity.ok().header(HttpConstants.HEADER_X_REVISION, profile.getRevision())
                .body(Result.ok(profile.getComment()));
    }

    /** 查询评论整组对话。 */
    @GetMapping("/comments/{id}/conversation")
    public Result<DiscussionConversationVO<CommentAdminVO>> commentConversation(@PathVariable String id,
            @Valid @ModelAttribute DiscussionConversationQueryDTO query) {
        return Result.ok(commentService.conversation(IdUtils.parse(id), query));
    }

    /** 按已读版本审核评论，目标也必须在手机账号的查询范围内。 */
    @PutMapping("/comments/batch-review")
    @SaCheckPermission({"blog:comment:query", "blog:comment:review"})
    public Result<BatchVersionsVO> reviewComments(@Valid @RequestBody BatchStatusDTO body) {
        for (BatchItemDTO item : body.getItems()) {
            commentService.detail(IdUtils.parse(item.getId()));
        }
        return Result.ok(commentService.reviewBatch(body.getItems(), body.getStatus()));
    }

    /** 查询当前留言和该条版本。 */
    @GetMapping("/messages/{id}")
    public ResponseEntity<Result<MessagePrivateVO>> message(@PathVariable String id) {
        ResourceVersion<MessagePrivateVO> profile = messageService.adminDetail(IdUtils.parse(id));
        return ResponseEntity.ok().header(HttpConstants.HEADER_X_REVISION, profile.getRevision())
                .body(Result.ok(profile.getValue()));
    }

    /** 查询留言整组对话。 */
    @GetMapping("/messages/{id}/conversation")
    public Result<DiscussionConversationVO<MessagePrivateVO>> messageConversation(@PathVariable String id,
            @Valid @ModelAttribute DiscussionConversationQueryDTO query) {
        return Result.ok(messageService.conversation(IdUtils.parse(id), query));
    }

    /** 按已读版本审核留言。 */
    @PutMapping("/messages/batch-review")
    @SaCheckPermission({"blog:message:query", "blog:message:review"})
    public Result<BatchVersionsVO> reviewMessages(@Valid @RequestBody BatchStatusDTO body) {
        messageService.adminDetail(IdUtils.parse(body.getItems().getFirst().getId()));
        return Result.ok(messageService.reviewBatch(body.getItems(), body.getStatus()));
    }

    /** 回复获准留言。 */
    @PostMapping("/messages/{id}/replies")
    @SaCheckPermission({"blog:message:query", "blog:message:review"})
    public ResponseEntity<Result<MessagePrivateVO>> reply(@PathVariable String id,
            @Valid @RequestBody MessageEditDTO body, HttpServletRequest request) {
        long messageId = IdUtils.parse(id);
        messageService.adminDetail(messageId);
        return ResponseEntity.status(201).body(Result.ok(messageService.replyAdmin(messageId, body, request)));
    }
}
