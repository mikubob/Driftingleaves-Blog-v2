package com.xuan.controller.blog;

import com.xuan.dto.PageQueryDTO;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.IMusicService;
import com.xuan.vo.MusicPublicVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 音乐前端控制器 - 提供博客端公开音乐列表查询相关的 REST API 接口
 * 面向博客前台背景音乐播放器，提供已启用展示的曲目元数据分页查询功能
 */
@Slf4j
@RestController("blogMusicController")
@RequestMapping("/blog/music")
@RequiredArgsConstructor
public class MusicController {

    private final IMusicService musicService;

    /**
     * 分页查询公开音乐列表
     * 此接口用于博客前台音乐播放器分页加载处于公开展示状态的曲目列表
     *
     * @param query 分页查询参数对象，包含页码与每页条数
     * @return 统一响应结果，包含公开曲目分页数据 {@link PageResult}（元素为 {@link MusicPublicVO}）
     */
    @GetMapping
    public Result<PageResult<MusicPublicVO>> list(@Valid @ModelAttribute PageQueryDTO query) {
        log.info("分页查询公开音乐列表");
        return Result.ok(musicService.publicItems(query));
    }
}
