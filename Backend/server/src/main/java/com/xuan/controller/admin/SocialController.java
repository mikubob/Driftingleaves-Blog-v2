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
 * 社交链接管理端前端控制器 - 提供后台首页社交链接管理相关的 REST API 接口
 * 包含社交链接排序查询与保存、分页列表查询、详情获取、新增、编辑、批量展示状态变更及批量删除等功能
 */
@Slf4j
@RestController("adminSocialController")
@RequestMapping("/admin/home/social-links")
@RequiredArgsConstructor
public class SocialController {

    private final ISocialService socialService;

    /**
     * 查询社交链接排序列表
     * 此接口用于后台获取首页社交链接当前的手动排序序列，供拖拽排序展示，需具备社交链接更新权限
     *
     * @return 封装后的社交链接排序项列表
     */
    @GetMapping("/sort-order")
    @SaCheckPermission("home:social:update")
    public Result<List<ManualOrderVO>> manualOrder() {
        log.info("查询社交链接排序");
        return Result.ok(socialService.manualOrder());
    }

    /**
     * 保存社交链接排序
     * 此接口用于持久化后台调整后的首页社交链接完整展示顺序，需具备社交链接更新权限
     *
     * @param body 手动排序提交参数（包含按新顺序排列的完整社交链接 ID 列表）
     * @return 统一成功响应，data 字段为空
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
     * 此接口用于后台按关键词和展示状态分页检索首页社交链接，并转换为管理端视图返回，需具备社交链接查询权限
     *
     * @param query 关键词与状态分页查询参数
     * @return 封装后的后台社交链接分页结果
     */
    @GetMapping
    @SaCheckPermission("home:social:query")
    public Result<PageResult<SocialAdminVO>> list(@Valid @ModelAttribute KeywordStatusQueryDTO query) {
        log.info("分页查询社交链接列表");
        // 1. 分页查询社交链接实体数据
        PageResult<HomeSocialLink> pageResult = socialService.listItems(query);
        // 2. 转换为管理端视图对象并返回
        return Result.ok(pageResult.map(SocialAdminVO::from));
    }

    /**
     * 根据 ID 查询社交链接详情
     * 此接口用于后台获取单条社交链接的平台名称、跳转地址与图标配置，需具备社交链接查询权限
     *
     * @param id 社交链接主键 ID 字符串
     * @return 封装后的后台社交链接详情对象
     */
    @GetMapping("/{id}")
    @SaCheckPermission("home:social:query")
    public Result<SocialAdminVO> detail(@PathVariable String id) {
        log.info("根据 ID 查询社交链接详情: id={}", id);
        return Result.ok(SocialAdminVO.from(socialService.detail(IdUtils.parse(id))));
    }

    /**
     * 新增社交链接
     * 此接口用于后台添加新的首页社交链接，创建成功后返回 201 状态码及新资源 Location 响应头，需具备社交链接创建权限
     *
     * @param request 社交链接创建参数
     * @return HTTP 201 响应实体，携带 Location 响应头及新建社交链接详情
     */
    @PostMapping
    @SaCheckPermission("home:social:create")
    public ResponseEntity<Result<SocialAdminVO>> create(@Valid @RequestBody SocialCreateDTO request) {
        log.info("新增社交链接");
        // 1. 新增首页社交链接记录
        HomeSocialLink result = socialService.create(request);
        // 2. 构建新资源 Location 地址并返回 201 响应
        String location = "/api/v1/admin/home/social-links/" + result.getSocialId();
        return ResponseEntity.created(URI.create(location)).body(Result.ok(SocialAdminVO.from(result)));
    }

    /**
     * 根据 ID 更新社交链接
     * 此接口用于后台修改指定首页社交链接的展示文案、地址或图标属性，需具备社交链接更新权限
     *
     * @param id 社交链接主键 ID 字符串
     * @param request 社交链接更新参数
     * @return 封装后的更新完成社交链接详情对象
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
     * 此接口用于后台批量控制指定社交链接在前台首页的显示与隐藏状态，需具备社交链接更新权限
     *
     * @param body 批量二值状态变更参数（包含社交链接 ID 列表与目标状态）
     * @return 统一成功响应，data 字段为空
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
     * 此接口用于后台批量移除指定的首页社交链接记录，需具备社交链接删除权限
     *
     * @param body 批量删除参数（包含待删除的社交链接 ID 列表）
     * @return 统一成功响应，data 字段为空
     */
    @PostMapping("/batch-delete")
    @SaCheckPermission("home:social:delete")
    public Result<Void> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除社交链接: count={}", body.getIds().size());
        socialService.deleteBatch(body.getIds());
        return Result.ok(null);
    }
}
