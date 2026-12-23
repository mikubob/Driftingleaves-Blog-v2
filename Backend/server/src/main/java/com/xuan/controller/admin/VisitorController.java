package com.xuan.controller.admin;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.dto.BatchBlockDTO;
import com.xuan.dto.BatchIdsDTO;
import com.xuan.dto.VisitorQueryDTO;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.IVisitorService;
import com.xuan.utils.IdUtils;
import com.xuan.vo.VisitorVO;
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
 * 访客管理端前端控制器 - 提供后台访客管理相关的 REST API 接口
 * 包含访客分页查询、详情获取、批量封禁、批量解封及批量删除等功能
 */
@Slf4j
@RestController
@RequestMapping("/admin/visitors")
@RequiredArgsConstructor
public class VisitorController {

    private final IVisitorService visitorService;

    /**
     * 分页查询访客列表
     * 此接口用于后台按 IP、地域、封禁状态及活跃时间等条件分页检索站点访客记录，需具备访客查询权限
     *
     * @param query 访客分页及条件查询参数
     * @return 封装后的访客分页结果
     */
    @GetMapping
    @SaCheckPermission("blog:visitor:query")
    public Result<PageResult<VisitorVO>> list(@Valid @ModelAttribute VisitorQueryDTO query) {
        log.info("分页查询访客列表");
        return Result.ok(visitorService.listVisitors(query));
    }

    /**
     * 根据 ID 查询访客详情
     * 此接口用于后台查看指定访客的 IP 归属地、访问统计及封禁截止时间等详细资料，需具备访客查询权限
     *
     * @param id 访客主键 ID 字符串
     * @return 封装后的访客详情对象
     */
    @GetMapping("/{id}")
    @SaCheckPermission("blog:visitor:query")
    public Result<VisitorVO> detail(@PathVariable String id) {
        log.info("根据 ID 查询访客详情: id={}", id);
        return Result.ok(visitorService.detail(IdUtils.parse(id)));
    }

    /**
     * 批量封禁访客 IP
     * 此接口用于后台批量限制指定恶意或异常访客在截止时间前的访问权限，需具备访客封禁权限
     *
     * @param body 批量封禁参数（包含访客 ID 列表与封禁截止时间）
     * @return 统一成功响应，data 字段为空
     */
    @PutMapping("/batch-block")
    @SaCheckPermission("blog:visitor:block")
    public Result<Void> block(@Valid @RequestBody BatchBlockDTO body) {
        log.info("批量封禁访客: count={}", body.getIds().size());
        visitorService.blockBatch(body.getIds(), body.getBlockedUntil());
        return Result.ok(null);
    }

    /**
     * 批量解除访客限制
     * 此接口用于后台批量解除指定访客的 IP 封禁状态，恢复正常访问，需具备访客解封权限
     *
     * @param body 批量操作参数（包含待解封的访客 ID 列表）
     * @return 统一成功响应，data 字段为空
     */
    @PutMapping("/batch-unblock")
    @SaCheckPermission("blog:visitor:unblock")
    public Result<Void> unblock(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量解封访客: count={}", body.getIds().size());
        visitorService.unblockBatch(body.getIds());
        return Result.ok(null);
    }

    /**
     * 批量删除访客
     * 此接口用于后台批量清理指定的访客档案记录，需具备访客删除权限
     *
     * @param body 批量删除参数（包含待删除的访客 ID 列表）
     * @return 统一成功响应，data 字段为空
     */
    @PostMapping("/batch-delete")
    @SaCheckPermission("blog:visitor:delete")
    public Result<Void> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除访客: count={}", body.getIds().size());
        visitorService.deleteBatch(body.getIds());
        return Result.ok(null);
    }
}
