package com.xuan.controller.cv;

import com.xuan.dto.ExperiencePublicQueryDTO;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.IExperienceService;
import com.xuan.vo.ExperiencePublicVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 简历经历前端控制器 - 提供简历端公开经历查询相关的 REST API 接口
 * 面向简历页公开访问，提供教育背景、工作经历与项目经验等公开经历的分页展示功能
 */
@Slf4j
@RestController("cvExperienceController")
@RequestMapping("/cv/experiences")
@RequiredArgsConstructor
public class ExperienceController {

    private final IExperienceService experienceService;

    /**
     * 分页查询公开经历列表
     * 此接口用于简历页按条件分页获取已公开展示的个人经历记录
     *
     * @param query 经历查询参数对象，包含分页信息及可选的经历类型等筛选条件
     * @return 统一响应结果，包含公开经历分页数据 {@link PageResult}（元素为 {@link ExperiencePublicVO}）
     */
    @GetMapping
    public Result<PageResult<ExperiencePublicVO>> list(@Valid @ModelAttribute ExperiencePublicQueryDTO query) {
        log.info("简历端分页查询公开经历列表");
        return Result.ok(experienceService.publicItems(query));
    }
}
