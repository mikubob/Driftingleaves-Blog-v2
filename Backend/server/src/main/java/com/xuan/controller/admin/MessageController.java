package com.xuan.controller.admin;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.dto.BatchIdsDTO;
import com.xuan.dto.BatchStatusDTO;
import com.xuan.dto.DiscussionConversationQueryDTO;
import com.xuan.dto.MessageAdminQueryDTO;
import com.xuan.dto.MessageEditDTO;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.IMessageService;
import com.xuan.utils.IdUtils;
import com.xuan.vo.DiscussionConversationVO;
import com.xuan.vo.MessagePrivateVO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 留言管理端前端控制器 - 提供后台留言管理相关的 REST API 接口
 * 包含留言分页查询、整组对话检索、详情获取、批量审核、批量删除及管理员回复等功能
 */
@Slf4j
@RestController("adminMessageController")
@RequestMapping("/admin/messages")
@RequiredArgsConstructor
public class MessageController {

    private final IMessageService messageService;

    /**
     * 分页查询后台留言列表
     * 此接口用于后台按审核状态、关键词等条件分页筛选站点留言（含私密字段），需具备留言查询权限
     *
     * @param query 后台留言分页及条件查询参数
     * @return 封装后的后台留言分页结果
     */
    @GetMapping
    @SaCheckPermission("blog:message:query")
    public Result<PageResult<MessagePrivateVO>> list(@Valid @ModelAttribute MessageAdminQueryDTO query) {
        log.info("分页查询后台留言列表");
        return Result.ok(messageService.adminMessages(query));
    }

    /**
     * 查询留言整组对话
     * 此接口用于后台查看指定留言对应的主留言及分页回复上下文，需具备留言查询权限
     *
     * @param id 目标留言主键 ID 字符串
     * @param query 对话子回复分页查询参数
     * @return 封装后的留言对话上下文详情对象
     */
    @GetMapping("/{id}/conversation")
    @SaCheckPermission("blog:message:query")
    public Result<DiscussionConversationVO<MessagePrivateVO>> conversation(@PathVariable String id,
            @Valid @ModelAttribute DiscussionConversationQueryDTO query) {
        log.info("查询后台留言对话: id={}", id);
        return Result.ok(messageService.conversation(IdUtils.parse(id), query));
    }

    /**
     * 根据 ID 查询留言详情
     * 此接口用于后台获取单条留言的完整内容、状态及留言者隐私信息，需具备留言查询权限
     *
     * @param id 留言主键 ID 字符串
     * @return 封装后的后台留言详情对象
     */
    @GetMapping("/{id}")
    @SaCheckPermission("blog:message:query")
    public Result<MessagePrivateVO> detail(@PathVariable String id) {
        log.info("根据 ID 查询后台留言详情: id={}", id);
        return Result.ok(messageService.adminDetail(IdUtils.parse(id)));
    }

    /**
     * 批量审核留言
     * 此接口用于后台批量变更指定留言的审核状态（如通过或驳回），需具备留言审核权限
     *
     * @param body 批量状态变更参数（包含留言 ID 列表与目标审核状态）
     * @return 统一成功响应，data 字段为空
     */
    @PutMapping("/batch-review")
    @SaCheckPermission("blog:message:review")
    public Result<Void> review(@Valid @RequestBody BatchStatusDTO body) {
        log.info("批量审核留言: count={}, status={}", body.getIds().size(), body.getStatus());
        messageService.reviewBatch(body.getIds(), body.getStatus());
        return Result.ok(null);
    }

    /**
     * 批量删除留言及子回复
     * 此接口用于后台批量删除指定留言及其关联的全部子回复记录，需具备留言处置权限
     *
     * @param body 批量删除参数（包含待删除的留言 ID 列表）
     * @return 统一成功响应，data 字段为空
     */
    @PostMapping("/batch-delete")
    @SaCheckPermission("blog:message:moderate")
    public Result<Void> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除留言: count={}", body.getIds().size());
        messageService.deleteBatch(body.getIds());
        return Result.ok(null);
    }

    /**
     * 后台回复留言
     * 此接口用于管理员在后台直接回复指定访客留言，创建成功后返回 201 状态码及新建回复详情，需具备留言审核权限
     *
     * @param id 目标留言主键 ID 字符串
     * @param request 管理员回复内容参数
     * @param httpRequest 当前 HTTP 请求对象，用于提取客户端 IP 与 User-Agent 等元信息
     * @return HTTP 201 响应实体，包含新建的后台留言回复详情
     */
    @PostMapping("/{id}/replies")
    @SaCheckPermission("blog:message:review")
    public ResponseEntity<Result<MessagePrivateVO>> reply(@PathVariable String id,
            @Valid @RequestBody MessageEditDTO request,
            HttpServletRequest httpRequest) {
        log.info("后台回复留言: id={}", id);
        // 1. 解析目标留言 ID 并创建管理员回复
        MessagePrivateVO reply = messageService.replyAdmin(IdUtils.parse(id), request, httpRequest);
        // 2. 返回 201 状态码及新建回复详情
        return ResponseEntity.status(201).body(Result.ok(reply));
    }
}
