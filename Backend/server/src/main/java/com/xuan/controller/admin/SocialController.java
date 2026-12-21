package com.xuan.controller.admin;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.dto.BatchBinaryStatusDTO;
import com.xuan.dto.BatchIdsDTO;
import com.xuan.dto.KeywordStatusQueryDTO;
import com.xuan.dto.ManualOrderDTO;
import com.xuan.dto.SocialCreateDTO;
import com.xuan.dto.SocialWriteDTO;
import com.xuan.entity.HomeSocialLink;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.ISocialService;
import com.xuan.utils.IdUtils;
import com.xuan.vo.ManualOrderVO;
import com.xuan.vo.SocialAdminVO;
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

import java.net.URI;
import java.util.List;

/**
 * 管理端社交链接接口
 */
@Slf4j
@RestController("adminSocialController")
@RequestMapping("/admin/home/social-links")
@RequiredArgsConstructor
public class SocialController {

    private final ISocialService socialService;

    /**
     * 查询社交链接排序
     *
     * @return 排序列表
     */
    @GetMapping("/sort-order")
    @SaCheckPermission("home:social:update")
    public Result<List<ManualOrderVO>> manualOrder() {
        log.info("查询社交链接排序");
        return Result.ok(socialService.manualOrder());
    }

    /**
     * 保存社交链接排序
     *
     * @param body 调整后的完整顺序
     * @return 成功结果
     */
    @PutMapping("/sort-order")
    @SaCheckPermission("home:social:update")
    public Result<Void> saveManualOrder(@Valid @RequestBody ManualOrderDTO body) {
        log.info("保存社交链接排序");
        socialService.saveManualOrder(body.getIds());
        return Result.ok(null);
    }

    /**
     * 分页查询社交链接列表
     *
     * @param query 查询参数
     * @return 社交链接分页结果
     */
    @GetMapping
    @SaCheckPermission("home:social:query")
    public Result<PageResult<SocialAdminVO>> list(@Valid @ModelAttribute KeywordStatusQueryDTO query) {
        log.info("分页查询社交链接列表");
        PageResult<HomeSocialLink> pageResult = socialService.listItems(query);
        return Result.ok(pageResult.map(SocialAdminVO::from));
    }

    /**
     * 根据 ID 查询社交链接详情
     *
     * @param id 社交链接 ID
     * @return 社交链接详情
     */
    @GetMapping("/{id}")
    @SaCheckPermission("home:social:query")
    public Result<SocialAdminVO> detail(@PathVariable String id) {
        log.info("根据 ID 查询社交链接详情: id={}", id);
        return Result.ok(SocialAdminVO.from(socialService.detail(IdUtils.parse(id))));
    }

    /**
     * 新增社交链接
     *
     * @param request 社交链接创建参数
     * @return 201 响应及 Location 响应头
     */
    @PostMapping
    @SaCheckPermission("home:social:create")
    public ResponseEntity<Result<SocialAdminVO>> create(@Valid @RequestBody SocialCreateDTO request) {
        log.info("新增社交链接");
        HomeSocialLink result = socialService.create(request);
        String location = "/api/v1/admin/home/social-links/" + result.getSocialId();
        return ResponseEntity.created(URI.create(location)).body(Result.ok(SocialAdminVO.from(result)));
    }

    /**
     * 根据 ID 更新社交链接
     *
     * @param id 社交链接 ID
     * @param request 社交链接更新参数
     * @return 更新后的社交链接详情
     */
    @PutMapping("/{id}")
    @SaCheckPermission("home:social:update")
    public Result<SocialAdminVO> update(@PathVariable String id,
            @Valid @RequestBody SocialWriteDTO request) {
        log.info("更新社交链接: id={}", id);
        return Result.ok(SocialAdminVO.from(socialService.update(IdUtils.parse(id), request)));
    }

    /**
     * 批量修改社交链接展示状态
     *
     * @param body 批量状态变更参数
     * @return 操作结果，数据为空
     */
    @PutMapping("/batch-status")
    @SaCheckPermission("home:social:update")
    public Result<Void> status(@Valid @RequestBody BatchBinaryStatusDTO body) {
        log.info("批量修改社交链接状态: count={}, status={}", body.getIds().size(), body.getStatus());
        socialService.changeStatusBatch(body.getIds(), body.getStatus());
        return Result.ok(null);
    }

    /**
     * 批量删除社交链接
     *
     * @param body 批量删除参数
     * @return 成功结果
     */
    @PostMapping("/batch-delete")
    @SaCheckPermission("home:social:delete")
    public Result<Void> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除社交链接: count={}", body.getIds().size());
        socialService.deleteBatch(body.getIds());
        return Result.ok(null);
    }
}
