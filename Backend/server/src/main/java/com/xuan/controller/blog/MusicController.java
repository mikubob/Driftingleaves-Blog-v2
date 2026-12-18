package com.xuan.controller.blog;

import com.xuan.dto.DisplayQueryDTO;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.IMusicService;
import com.xuan.vo.MusicPublicVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 博客端音乐接口
 */
@RestController("blogMusicController")
@RequestMapping("/blog/music")
@RequiredArgsConstructor
public class MusicController {

    private final IMusicService musicService;

    /** 分页查询公开音乐列表，只返回展示中的曲目。 */
    @GetMapping
    public Result<PageResult<MusicPublicVO>> list(@Valid @ModelAttribute DisplayQueryDTO query) {
        return Result.ok(musicService.publicItems(query));
    }
}
