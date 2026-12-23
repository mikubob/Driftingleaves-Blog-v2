package com.xuan.controller.cv;

import com.xuan.dto.PageQueryDTO;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.ISkillService;
import com.xuan.vo.SkillPublicVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 简历技能前端控制器 - 提供简历端公开技能查询相关的 REST API 接口
 * 面向简历页公开访问，提供个人技术栈与专业技能清单的分页展示功能
 */
@Slf4j
@RestController("cvSkillController")
@RequestMapping("/cv/skills")
@RequiredArgsConstructor
public class SkillController {

    private final ISkillService skillService;

    /**
     * 分页查询公开技能列表
     * 此接口用于简历页分页获取已公开展示的个人技能条目列表
     *
     * @param query 分页查询参数对象，包含页码与每页条数
     * @return 统一响应结果，包含公开技能分页数据 {@link PageResult}（元素为 {@link SkillPublicVO}）
     */
    @GetMapping
    public Result<PageResult<SkillPublicVO>> list(@Valid @ModelAttribute PageQueryDTO query) {
        log.info("简历端分页查询公开技能列表");
        return Result.ok(skillService.publicItems(query));
    }
}
