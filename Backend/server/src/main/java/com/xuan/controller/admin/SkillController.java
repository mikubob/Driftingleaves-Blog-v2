package com.xuan.controller.admin;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.dto.BatchBinaryStatusDTO;
import com.xuan.dto.BatchIdsDTO;
import com.xuan.dto.KeywordStatusQueryDTO;
import com.xuan.dto.ManualOrderDTO;
import com.xuan.dto.SkillCreateDTO;
import com.xuan.dto.SkillWriteDTO;
import com.xuan.entity.CvSkill;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.ISkillService;
import com.xuan.utils.IdUtils;
import com.xuan.vo.ManualOrderVO;
import com.xuan.vo.SkillAdminVO;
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
 * 简历技能管理端前端控制器 - 提供后台简历技能管理相关的 REST API 接口
 * 包含技能排序查询与保存、分页列表查询、详情获取、新增、编辑、批量展示状态变更及批量删除等功能
 */
@Slf4j
@RestController("adminSkillController")
@RequestMapping("/admin/cv/skills")
@RequiredArgsConstructor
public class SkillController {

    private final ISkillService skillService;

    /**
     * 查询技能排序列表
     * 此接口用于后台获取简历技能当前的手动排序序列，供排序调整页面展示，需具备技能更新权限
     *
     * @return 封装后的技能排序项列表
     */
    @GetMapping("/sort-order")
    @SaCheckPermission("cv:skill:update")
    public Result<List<ManualOrderVO>> manualOrder() {
        log.info("查询技能排序");
        return Result.ok(skillService.manualOrder());
    }

    /**
     * 保存技能排序
     * 此接口用于持久化后台调整后的简历技能完整展示顺序，需具备技能更新权限
     *
     * @param body 手动排序提交参数（包含按新顺序排列的完整技能 ID 列表）
     * @return 统一成功响应，data 字段为空
     */
    @PutMapping("/sort-order")
    @SaCheckPermission("cv:skill:update")
    public Result<Void> saveManualOrder(@Valid @RequestBody ManualOrderDTO body) {
        log.info("保存技能排序");
        skillService.saveManualOrder(body.getIds());
        return Result.ok(null);
    }

    /**
     * 分页查询技能列表
     * 此接口用于后台按关键词和展示状态分页检索简历技能，并转换为管理端视图返回，需具备技能查询权限
     *
     * @param query 关键词与状态分页查询参数
     * @return 封装后的后台技能分页结果
     */
    @GetMapping
    @SaCheckPermission("cv:skill:query")
    public Result<PageResult<SkillAdminVO>> list(@Valid @ModelAttribute KeywordStatusQueryDTO query) {
        log.info("分页查询技能列表");
        // 1. 分页查询技能实体数据
        PageResult<CvSkill> pageResult = skillService.listItems(query);
        // 2. 转换为管理端视图对象并返回
        return Result.ok(pageResult.map(SkillAdminVO::from));
    }

    /**
     * 根据 ID 查询技能详情
     * 此接口用于后台获取单条简历技能的名称、熟练度与展示配置，需具备技能查询权限
     *
     * @param id 技能主键 ID 字符串
     * @return 封装后的后台技能详情对象
     */
    @GetMapping("/{id}")
    @SaCheckPermission("cv:skill:query")
    public Result<SkillAdminVO> detail(@PathVariable String id) {
        log.info("根据 ID 查询技能详情: id={}", id);
        return Result.ok(SkillAdminVO.from(skillService.detail(IdUtils.parse(id))));
    }

    /**
     * 新增简历技能
     * 此接口用于后台添加新的简历技能项，创建成功后返回 201 状态码及新资源 Location 响应头，需具备技能创建权限
     *
     * @param request 简历技能创建参数
     * @return HTTP 201 响应实体，携带 Location 响应头及新建技能详情
     */
    @PostMapping
    @SaCheckPermission("cv:skill:create")
    public ResponseEntity<Result<SkillAdminVO>> create(@Valid @RequestBody SkillCreateDTO request) {
        log.info("新增技能");
        // 1. 新增简历技能记录
        CvSkill result = skillService.create(request);
        // 2. 构建新资源 Location 地址并返回 201 响应
        String location = "/api/v1/admin/cv/skills/" + result.getSkillId();
        return ResponseEntity.created(URI.create(location)).body(Result.ok(SkillAdminVO.from(result)));
    }

    /**
     * 根据 ID 更新技能
     * 此接口用于后台修改指定简历技能的名称、分组、熟练度或描述信息，需具备技能更新权限
     *
     * @param id 技能主键 ID 字符串
     * @param request 简历技能更新参数
     * @return 封装后的更新完成技能详情对象
     */
    @PutMapping("/{id}")
    @SaCheckPermission("cv:skill:update")
    public Result<SkillAdminVO> update(@PathVariable String id,
            @Valid @RequestBody SkillWriteDTO request) {
        log.info("更新技能: id={}", id);
        return Result.ok(SkillAdminVO.from(skillService.update(IdUtils.parse(id), request)));
    }

    /**
     * 批量修改技能展示状态
     * 此接口用于后台批量控制指定简历技能在前台简历页的显示与隐藏状态，需具备技能更新权限
     *
     * @param body 批量二值状态变更参数（包含技能 ID 列表与目标状态）
     * @return 统一成功响应，data 字段为空
     */
    @PutMapping("/batch-status")
    @SaCheckPermission("cv:skill:update")
    public Result<Void> status(@Valid @RequestBody BatchBinaryStatusDTO body) {
        log.info("批量修改技能状态: count={}, status={}", body.getIds().size(), body.getStatus());
        skillService.changeStatusBatch(body.getIds(), body.getStatus());
        return Result.ok(null);
    }

    /**
     * 批量删除技能
     * 此接口用于后台批量移除指定的简历技能记录，需具备技能删除权限
     *
     * @param body 批量删除参数（包含待删除的技能 ID 列表）
     * @return 统一成功响应，data 字段为空
     */
    @PostMapping("/batch-delete")
    @SaCheckPermission("cv:skill:delete")
    public Result<Void> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除技能: count={}", body.getIds().size());
        skillService.deleteBatch(body.getIds());
        return Result.ok(null);
    }
}
