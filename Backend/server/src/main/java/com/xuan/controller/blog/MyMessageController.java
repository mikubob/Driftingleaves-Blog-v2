package com.xuan.controller.blog;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.dto.MessageOwnQueryDTO;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.IMessageService;
import com.xuan.utils.IdUtils;
import com.xuan.vo.MessagePrivateVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 本人留言前端控制器 - 提供当前登录用户个人留言查询与删除相关的 REST API 接口
 * 面向博客前台个人中心，提供本人发表留言（含私密留言）的分页查看及级联删除能力
 */
@Slf4j
@RestController("meMessageController")
@RequestMapping("/blog/me/messages")
@RequiredArgsConstructor
public class MyMessageController {

    private final IMessageService messageService;

    /**
     * 分页查询本人留言列表
     * 此接口用于博客前台个人中心按条件分页查看当前登录用户发表过的留言及审核状态
     *
     * @param query 本人留言查询参数对象，包含分页信息与状态筛选条件
     * @return 统一响应结果，包含本人留言分页数据 {@link PageResult}（元素为 {@link MessagePrivateVO}）
     */
    @GetMapping
    public Result<PageResult<MessagePrivateVO>> list(@Valid @ModelAttribute MessageOwnQueryDTO query) {
        log.info("分页查询本人留言列表");
        return Result.ok(messageService.ownMessages(query));
    }

    /**
     * 删除本人留言及其子回复
     * 此接口用于具备删除本人留言权限的用户删除自己发表的指定留言及其下级子回复
     *
     * @param id 待删除的留言主键 ID 字符串
     * @return 统一响应结果，删除成功时数据为 null
     */
    @DeleteMapping("/{id}")
    @SaCheckPermission("blog:message:deleteOwn")
    public Result<Void> delete(@PathVariable String id) {
        log.info("删除本人留言: id={}", id);
        messageService.deleteOwn(IdUtils.parse(id));
        return Result.ok(null);
    }
}
