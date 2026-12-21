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
 * 管理端简历技能接口
 */
@Slf4j
@RestController("adminSkillController")
@RequestMapping("/admin/cv/skills")
@RequiredArgsConstructor
public class SkillController {

    private final ISkillService skillService;

    /**
     * 查询技能排序
     *
     * @return 排序列表
     */
    @GetMapping("/sort-order")
    @SaCheckPermission("cv:skill:update")
    public Result<List<ManualOrderVO>> manualOrder() {
        log.info("查询技能排序");
        return Result.ok(skillService.manualOrder());
    }

    /**
     * 保存技能排序
     *
     * @param body 调整后的完整顺序
     * @return 成功结果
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
     *
     * @param query 查询参数
     * @return 技能分页结果
     */
    @GetMapping
    @SaCheckPermission("cv:skill:query")
    public Result<PageResult<SkillAdminVO>> list(@Valid @ModelAttribute KeywordStatusQueryDTO query) {
        log.info("分页查询技能列表");
        PageResult<CvSkill> pageResult = skillService.listItems(query);
        return Result.ok(pageResult.map(SkillAdminVO::from));
    }

    /**
     * 根据 ID 查询技能详情
     *
     * @param id 技能 ID
     * @return 技能详情
     */
    @GetMapping("/{id}")
    @SaCheckPermission("cv:skill:query")
    public Result<SkillAdminVO> detail(@PathVariable String id) {
        log.info("根据 ID 查询技能详情: id={}", id);
        return Result.ok(SkillAdminVO.from(skillService.detail(IdUtils.parse(id))));
    }

    /**
     * 新增技能
     *
     * @param request 技能创建参数
     * @return 201 响应及 Location 响应头
     */
    @PostMapping
    @SaCheckPermission("cv:skill:create")
    public ResponseEntity<Result<SkillAdminVO>> create(@Valid @RequestBody SkillCreateDTO request) {
        log.info("新增技能");
        CvSkill result = skillService.create(request);
        String location = "/api/v1/admin/cv/skills/" + result.getSkillId();
        return ResponseEntity.created(URI.create(location)).body(Result.ok(SkillAdminVO.from(result)));
    }

    /**
     * 根据 ID 更新技能
     *
     * @param id 技能 ID
     * @param request 技能更新参数
     * @return 更新后的技能详情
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
     *
     * @param body 批量状态变更参数
     * @return 操作结果，数据为空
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
     *
     * @param body 批量删除参数
     * @return 成功结果
     */
    @PostMapping("/batch-delete")
    @SaCheckPermission("cv:skill:delete")
    public Result<Void> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除技能: count={}", body.getIds().size());
        skillService.deleteBatch(body.getIds());
        return Result.ok(null);
    }
}
