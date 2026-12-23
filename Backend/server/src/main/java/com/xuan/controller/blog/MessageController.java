package com.xuan.controller.blog;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.annotation.RateLimit;
import com.xuan.dto.DiscussionPublicQueryDTO;
import com.xuan.dto.MessageCreateDTO;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.IMessageService;
import com.xuan.vo.MessagePrivateVO;
import com.xuan.vo.MessagePublicVO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 留言板前端控制器 - 提供博客端公开留言查询与发表相关的 REST API 接口
 * 面向博客前台留言板页面，提供公开留言分页浏览及带验证码校验的用户发表留言功能
 */
@Slf4j
@RestController("blogMessageController")
@RequestMapping("/blog/messages")
@RequiredArgsConstructor
public class MessageController {

    private final IMessageService messageService;

    /**
     * 分页查询前台留言列表
     * 此接口用于博客前台留言板分页加载已通过审核的公开留言及回复列表
     *
     * @param query 讨论查询参数对象，包含分页信息与排序筛选条件
     * @return 统一响应结果，包含公开留言分页数据 {@link PageResult}（元素为 {@link MessagePublicVO}）
     */
    @GetMapping
    public Result<PageResult<MessagePublicVO>> list(@Valid @ModelAttribute DiscussionPublicQueryDTO query) {
        log.info("分页查询前台留言列表");
        return Result.ok(messageService.publicMessages(query));
    }

    /**
     * 发表留言
     * 此接口用于具备留言权限的登录用户在留言板发表公开或私密留言，需通过算术验证码与用户限流校验
     *
     * @param request 留言创建参数对象，包含留言内容、私密标记、父留言 ID 及算术验证码信息
     * @param httpRequest 当前 HTTP 请求对象，用于提取客户端 IP 与浏览器环境
     * @return HTTP 201 响应，包含新建留言的本人可见详情 {@link MessagePrivateVO}
     */
    @PostMapping
    @SaCheckPermission("blog:message:create")
    @RateLimit(value = "message-create", limit = 10, dimension = RateLimit.Dimension.USER)
    public ResponseEntity<Result<MessagePrivateVO>> create(@Valid @RequestBody MessageCreateDTO request,
            HttpServletRequest httpRequest) {
        log.info("发表前台留言");
        // 1. 校验算术验证码并创建留言记录
        MessagePrivateVO message = messageService.createWithCaptcha(request, httpRequest);
        // 2. 返回 201 创建响应及新建留言数据
        return ResponseEntity.status(201).body(Result.ok(message));
    }
}
