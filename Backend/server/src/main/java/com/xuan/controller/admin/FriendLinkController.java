package com.xuan.controller.admin;

import java.net.URI;
import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.dto.BatchIdsDTO;
import com.xuan.dto.LinkBatchStatusDTO;
import com.xuan.dto.LinkCreateDTO;
import com.xuan.dto.LinkQueryDTO;
import com.xuan.dto.LinkWriteDTO;
import com.xuan.dto.ManualOrderDTO;
import com.xuan.entity.BlogFriendLink;
import com.xuan.model.ManualOrderRow;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.IFriendLinkService;
import com.xuan.utils.IdUtils;
import com.xuan.vo.AdminLinkVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 管理端友情链接接口
 */
@Slf4j
@RestController
@RequestMapping("/admin/links")
@RequiredArgsConstructor
public class FriendLinkController {

    private final IFriendLinkService friendLinkService;

    /**
     * 查询友情链接排序
     *
     * @return 排序列表
     */
    @GetMapping("/sort-order")
    @SaCheckPermission("blog:link:update")
    public Result<List<ManualOrderRow>> manualOrder() {
        log.info("查询友情链接排序");
        return Result.ok(friendLinkService.manualOrder());
    }

    /**
     * 保存友情链接排序
     *
     * @param body 调整后的完整顺序
     * @return 成功结果
     */
    @PutMapping("/sort-order")
    @SaCheckPermission("blog:link:update")
    public Result<Void> saveManualOrder(@Valid @RequestBody ManualOrderDTO body) {
        log.info("保存友情链接排序");
        friendLinkService.saveManualOrder(body.ids());
        return Result.ok(null);
    }

    /**
     * 分页查询友情链接列表
     *
     * @param query 查询参数
     * @return 友链分页结果
     */
    @GetMapping
    @SaCheckPermission("blog:link:query")
    public Result<PageResult<AdminLinkVO>> list(@Valid @ModelAttribute LinkQueryDTO query) {
        log.info("分页查询友情链接列表");
        PageResult<AdminLinkVO> pageResult = friendLinkService.listLinks(query);
        return Result.ok(pageResult);
    }

    /**
     * 根据 ID 查询友情链接详情
     *
     * @param linkId 友链 ID
     * @return 友链详情
     */
    @GetMapping("/{linkId}")
    @SaCheckPermission("blog:link:query")
    public Result<AdminLinkVO> detail(@PathVariable String linkId) {
        log.info("根据 ID 查询友情链接详情: linkId={}", linkId);
        return Result.ok(friendLinkService.detail(IdUtils.parse(linkId)));
    }

    /**
     * 创建友情链接
     *
     * @param body 友链创建参数
     * @return 201 响应及详情 Location
     */
    @PostMapping
    @SaCheckPermission("blog:link:create")
    public ResponseEntity<Result<BlogFriendLink>> create(@Valid @RequestBody LinkCreateDTO body) {
        log.info("创建友情链接");
        BlogFriendLink link = friendLinkService.create(body);
        String location = "/api/v1/admin/links/" + link.getLinkId();
        return ResponseEntity.created(URI.create(location)).body(Result.ok(link));
    }

    /**
     * 根据 ID 更新友情链接
     *
     * @param linkId 友链 ID
     * @param body 友链更新参数
     * @return 更新后的友链详情
     */
    @PutMapping("/{linkId}")
    @SaCheckPermission("blog:link:update")
    public Result<BlogFriendLink> update(@PathVariable String linkId,
            @Validated(LinkWriteDTO.Replace.class) @RequestBody LinkWriteDTO body) {
        log.info("更新友情链接: linkId={}", linkId);
        return Result.ok(friendLinkService.update(IdUtils.parse(linkId), body));
    }

    /**
     * 批量修改友情链接状态
     *
     * @param body 批量状态变更参数
     * @return 操作结果，数据为空
     */
    @PutMapping("/batch-status")
    @SaCheckPermission("blog:link:update")
    public Result<Void> status(@Valid @RequestBody LinkBatchStatusDTO body) {
        log.info("批量修改友情链接状态: count={}, status={}", body.getIds().size(), body.getStatus());
        friendLinkService.changeStatusBatch(body.getIds(), body.getStatus());
        return Result.ok(null);
    }

    /**
     * 批量删除友情链接
     *
     * @param body 批量删除参数
     * @return 成功结果
     */
    @PostMapping("/batch-delete")
    @SaCheckPermission("blog:link:delete")
    public Result<Void> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除友情链接: count={}", body.getIds().size());
        friendLinkService.deleteBatch(body.getIds());
        return Result.ok(null);
    }
}
