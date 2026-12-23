package com.xuan.controller.admin;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.dto.BatchIdsDTO;
import com.xuan.dto.OperationLogQueryDTO;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.IOperationLogService;
import com.xuan.utils.IdUtils;
import com.xuan.vo.OperationLogDetailVO;
import com.xuan.vo.OperationLogTypeVO;
import com.xuan.vo.OperationLogVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 操作日志管理端前端控制器 - 提供后台操作日志管理相关的 REST API 接口
 * 包含操作类型字典查询、日志分页检索、单条日志详情获取及批量删除等功能
 */
@Slf4j
@RestController
@RequestMapping("/admin/operation-logs")
@RequiredArgsConstructor
public class OperationLogController {

    private final IOperationLogService operationLogService;

    /**
     * 查询操作类型字典
     * 此接口用于后台日志筛选下拉框加载全部支持的操作类型定义，需具备系统日志查询权限
     *
     * @return 封装后的操作类型字典项列表
     */
    @GetMapping("/types")
    @SaCheckPermission("sys:log:query")
    public Result<List<OperationLogTypeVO>> listTypes() {
        log.info("查询操作类型字典");
        return Result.ok(operationLogService.listTypes());
    }

    /**
     * 分页查询操作日志列表
     * 此接口用于后台按操作人、操作类型、时间范围与结果状态等条件分页检索审计日志，需具备系统日志查询权限
     *
     * @param query 操作日志分页及条件查询参数
     * @return 封装后的操作日志分页结果
     */
    @GetMapping
    @SaCheckPermission("sys:log:query")
    public Result<PageResult<OperationLogVO>> list(@Valid @ModelAttribute OperationLogQueryDTO query) {
        log.info("分页查询操作日志列表");
        return Result.ok(operationLogService.listLogs(query));
    }

    /**
     * 根据 ID 查询操作日志详情
     * 此接口用于后台查看单条操作日志的完整请求参数、执行结果与异常堆栈等信息，需具备系统日志查询权限
     *
     * @param id 操作日志主键 ID 字符串
     * @return 封装后的操作日志详情对象
     */
    @GetMapping("/{id}")
    @SaCheckPermission("sys:log:query")
    public Result<OperationLogDetailVO> detail(@PathVariable String id) {
        log.info("根据 ID 查询操作日志详情: id={}", id);
        return Result.ok(operationLogService.detail(IdUtils.parse(id)));
    }

    /**
     * 批量删除操作日志
     * 此接口用于后台批量清理指定的历史操作日志记录，需具备系统日志删除权限
     *
     * @param body 批量删除参数（包含待删除的操作日志 ID 列表）
     * @return 统一成功响应，data 字段为空
     */
    @PostMapping("/batch-delete")
    @SaCheckPermission("sys:log:delete")
    public Result<Void> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除操作日志: count={}", body.getIds().size());
        operationLogService.deleteBatch(body.getIds());
        return Result.ok(null);
    }
}
