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
 * 管理端简历经历接口
 */
@Slf4j
@RestController("adminExperienceController")
@RequestMapping("/admin/cv/experiences")
@RequiredArgsConstructor
public class ExperienceController {

    private final IExperienceService experienceService;

    /**
     * 查询经历排序
     *
     * @return 排序列表
     */
    @GetMapping("/sort-order")
    @SaCheckPermission("cv:experience:update")
    public Result<List<ManualOrderVO>> manualOrder() {
        log.info("查询经历排序");
        return Result.ok(experienceService.manualOrder());
    }

    /**
     * 保存经历排序
     *
     * @param body 调整后的完整顺序
     * @return 成功结果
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
     *
     * @param query 查询参数
     * @return 经历分页结果
     */
    @GetMapping
    @SaCheckPermission("cv:experience:query")
    public Result<PageResult<ExperienceAdminVO>> list(@Valid @ModelAttribute ExperienceQueryDTO query) {
        log.info("分页查询经历列表");
        PageResult<CvExperience> pageResult = experienceService.listItems(query);
        return Result.ok(pageResult.map(ExperienceAdminVO::from));
    }

    /**
     * 根据 ID 查询经历详情
     *
     * @param id 经历 ID
     * @return 经历详情
     */
    @GetMapping("/{id}")
    @SaCheckPermission("cv:experience:query")
    public Result<ExperienceAdminVO> detail(@PathVariable String id) {
        log.info("根据 ID 查询经历详情: id={}", id);
        return Result.ok(ExperienceAdminVO.from(experienceService.detail(IdUtils.parse(id))));
    }

    /**
     * 新增经历
     *
     * @param request 经历创建参数
     * @return 201 响应及 Location 响应头
     */
    @PostMapping
    @SaCheckPermission("cv:experience:create")
    public ResponseEntity<Result<ExperienceAdminVO>> create(@Valid @RequestBody ExperienceCreateDTO request) {
        log.info("新增经历");
        CvExperience result = experienceService.create(request);
        String location = "/api/v1/admin/cv/experiences/" + result.getExperienceId();
        return ResponseEntity.created(URI.create(location)).body(Result.ok(ExperienceAdminVO.from(result)));
    }

    /**
     * 根据 ID 更新经历
     *
     * @param id 经历 ID
     * @param request 经历更新参数
     * @return 更新后的经历详情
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
     *
     * @param body 批量状态变更参数
     * @return 操作结果，数据为空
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
     *
     * @param body 批量删除参数
     * @return 成功结果
     */
    @PostMapping("/batch-delete")
    @SaCheckPermission("cv:experience:delete")
    public Result<Void> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除经历: count={}", body.getIds().size());
        experienceService.deleteBatch(body.getIds());
        return Result.ok(null);
    }
}
