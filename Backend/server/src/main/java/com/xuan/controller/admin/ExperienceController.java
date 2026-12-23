package com.xuan.controller.admin;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.dto.BatchBinaryStatusDTO;
import com.xuan.dto.BatchIdsDTO;
import com.xuan.dto.ExperienceCreateDTO;
import com.xuan.dto.ExperienceQueryDTO;
import com.xuan.dto.ExperienceWriteDTO;
import com.xuan.dto.ManualOrderDTO;
import com.xuan.entity.CvExperience;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.IExperienceService;
import com.xuan.utils.IdUtils;
import com.xuan.vo.ExperienceAdminVO;
import com.xuan.vo.ManualOrderVO;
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
 * 简历经历管理端前端控制器 - 提供后台简历经历管理相关的 REST API 接口
 * 包含经历排序查询与保存、分页列表查询、详情获取、新增、编辑、批量展示状态变更及批量删除等功能
 */
@Slf4j
@RestController("adminExperienceController")
@RequestMapping("/admin/cv/experiences")
@RequiredArgsConstructor
public class ExperienceController {

    private final IExperienceService experienceService;

    /**
     * 查询经历排序列表
     * 此接口用于后台获取简历经历当前的手动排序序列，供排序调整页面展示，需具备经历更新权限
     *
     * @return 封装后的经历排序项列表
     */
    @GetMapping("/sort-order")
    @SaCheckPermission("cv:experience:update")
    public Result<List<ManualOrderVO>> manualOrder() {
        log.info("查询经历排序");
        return Result.ok(experienceService.manualOrder());
    }

    /**
     * 保存经历排序
     * 此接口用于持久化后台调整后的简历经历完整展示顺序，需具备经历更新权限
     *
     * @param body 手动排序提交参数（包含按新顺序排列的完整经历 ID 列表）
     * @return 统一成功响应，data 字段为空
     */
    @PutMapping("/sort-order")
    @SaCheckPermission("cv:experience:update")
    public Result<Void> saveManualOrder(@Valid @RequestBody ManualOrderDTO body) {
        log.info("保存经历排序");
        experienceService.saveManualOrder(body.getIds());
        return Result.ok(null);
    }

    /**
     * 分页查询经历列表
     * 此接口用于后台按类型、关键词、状态等条件分页检索简历经历，并转换为管理端视图返回，需具备经历查询权限
     *
     * @param query 简历经历分页及条件查询参数
     * @return 封装后的后台经历分页结果
     */
    @GetMapping
    @SaCheckPermission("cv:experience:query")
    public Result<PageResult<ExperienceAdminVO>> list(@Valid @ModelAttribute ExperienceQueryDTO query) {
        log.info("分页查询经历列表");
        // 1. 分页查询经历实体数据
        PageResult<CvExperience> pageResult = experienceService.listItems(query);
        // 2. 转换为管理端视图对象并返回
        return Result.ok(pageResult.map(ExperienceAdminVO::from));
    }

    /**
     * 根据 ID 查询经历详情
     * 此接口用于后台获取单条简历经历的完整内容，供详情查看或编辑回显，需具备经历查询权限
     *
     * @param id 经历主键 ID 字符串
     * @return 封装后的后台经历详情对象
     */
    @GetMapping("/{id}")
    @SaCheckPermission("cv:experience:query")
    public Result<ExperienceAdminVO> detail(@PathVariable String id) {
        log.info("根据 ID 查询经历详情: id={}", id);
        return Result.ok(ExperienceAdminVO.from(experienceService.detail(IdUtils.parse(id))));
    }

    /**
     * 新增简历经历
     * 此接口用于后台创建新的简历经历记录，创建成功后返回 201 状态码及新资源 Location 响应头，需具备经历创建权限
     *
     * @param request 简历经历创建参数
     * @return HTTP 201 响应实体，携带 Location 响应头及新建经历详情
     */
    @PostMapping
    @SaCheckPermission("cv:experience:create")
    public ResponseEntity<Result<ExperienceAdminVO>> create(@Valid @RequestBody ExperienceCreateDTO request) {
        log.info("新增经历");
        // 1. 创建简历经历记录
        CvExperience result = experienceService.create(request);
        // 2. 构建新资源 Location 地址并返回 201 响应
        String location = "/api/v1/admin/cv/experiences/" + result.getExperienceId();
        return ResponseEntity.created(URI.create(location)).body(Result.ok(ExperienceAdminVO.from(result)));
    }

    /**
     * 根据 ID 更新经历
     * 此接口用于后台修改指定简历经历的时间、标题、描述等信息，需具备经历更新权限
     *
     * @param id 经历主键 ID 字符串
     * @param request 简历经历更新参数
     * @return 封装后的更新完成经历详情对象
     */
    @PutMapping("/{id}")
    @SaCheckPermission("cv:experience:update")
    public Result<ExperienceAdminVO> update(@PathVariable String id,
            @Valid @RequestBody ExperienceWriteDTO request) {
        log.info("更新经历: id={}", id);
        return Result.ok(ExperienceAdminVO.from(experienceService.update(IdUtils.parse(id), request)));
    }

    /**
     * 批量修改经历展示状态
     * 此接口用于后台批量控制指定简历经历在前台简历页的显示与隐藏状态，需具备经历更新权限
     *
     * @param body 批量二值状态变更参数（包含经历 ID 列表与目标状态）
     * @return 统一成功响应，data 字段为空
     */
    @PutMapping("/batch-status")
    @SaCheckPermission("cv:experience:update")
    public Result<Void> status(@Valid @RequestBody BatchBinaryStatusDTO body) {
        log.info("批量修改经历状态: count={}, status={}", body.getIds().size(), body.getStatus());
        experienceService.changeStatusBatch(body.getIds(), body.getStatus());
        return Result.ok(null);
    }

    /**
     * 批量删除经历
     * 此接口用于后台批量移除指定的简历经历记录，需具备经历删除权限
     *
     * @param body 批量删除参数（包含待删除的经历 ID 列表）
     * @return 统一成功响应，data 字段为空
     */
    @PostMapping("/batch-delete")
    @SaCheckPermission("cv:experience:delete")
    public Result<Void> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除经历: count={}", body.getIds().size());
        experienceService.deleteBatch(body.getIds());
        return Result.ok(null);
    }
}
