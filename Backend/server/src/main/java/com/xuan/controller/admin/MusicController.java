package com.xuan.controller.admin;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.dto.BatchBinaryStatusDTO;
import com.xuan.dto.BatchIdsDTO;
import com.xuan.dto.KeywordStatusQueryDTO;
import com.xuan.dto.ManualOrderDTO;
import com.xuan.dto.MusicCreateDTO;
import com.xuan.dto.MusicWriteDTO;
import com.xuan.entity.BlogMusic;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.IMusicService;
import com.xuan.utils.IdUtils;
import com.xuan.vo.ManualOrderVO;
import com.xuan.vo.MusicAdminVO;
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
 * 音乐管理端前端控制器 - 提供后台音乐管理相关的 REST API 接口
 * 包含音乐排序查询与保存、分页列表查询、详情获取、新增、编辑、批量展示状态变更及批量删除等功能
 */
@Slf4j
@RestController("adminMusicController")
@RequestMapping("/admin/music")
@RequiredArgsConstructor
public class MusicController {

    private final IMusicService musicService;

    /**
     * 查询音乐排序列表
     * 此接口用于后台获取音乐歌单当前的手动排序序列，供拖拽排序展示，需具备音乐更新权限
     *
     * @return 封装后的音乐排序项列表
     */
    @GetMapping("/sort-order")
    @SaCheckPermission("blog:music:update")
    public Result<List<ManualOrderVO>> manualOrder() {
        log.info("查询音乐排序");
        return Result.ok(musicService.manualOrder());
    }

    /**
     * 保存音乐排序
     * 此接口用于持久化后台调整后的音乐列表完整播放顺序，需具备音乐更新权限
     *
     * @param body 手动排序提交参数（包含按新顺序排列的完整音乐 ID 列表）
     * @return 统一成功响应，data 字段为空
     */
    @PutMapping("/sort-order")
    @SaCheckPermission("blog:music:update")
    public Result<Void> saveManualOrder(@Valid @RequestBody ManualOrderDTO body) {
        log.info("保存音乐排序");
        musicService.saveManualOrder(body.getIds());
        return Result.ok(null);
    }

    /**
     * 分页查询音乐列表
     * 此接口用于后台按关键词和展示状态分页检索音乐曲目，并转换为管理端视图返回，需具备音乐查询权限
     *
     * @param query 关键词与状态分页查询参数
     * @return 封装后的后台音乐分页结果
     */
    @GetMapping
    @SaCheckPermission("blog:music:query")
    public Result<PageResult<MusicAdminVO>> list(@Valid @ModelAttribute KeywordStatusQueryDTO query) {
        log.info("分页查询音乐列表");
        // 1. 分页查询音乐实体数据
        PageResult<BlogMusic> pageResult = musicService.listItems(query);
        // 2. 转换为管理端视图对象并返回
        return Result.ok(pageResult.map(MusicAdminVO::from));
    }

    /**
     * 根据 ID 查询音乐详情
     * 此接口用于后台查看指定音乐的生效元数据、关联站内音频 ID 及手动覆盖配置项，需具备音乐查询权限
     *
     * @param id 音乐主键 ID 字符串
     * @return 封装后的后台音乐详情对象
     */
    @GetMapping("/{id}")
    @SaCheckPermission("blog:music:query")
    public Result<MusicAdminVO> detail(@PathVariable String id) {
        log.info("根据 ID 查询音乐详情: id={}", id);
        return Result.ok(MusicAdminVO.from(musicService.detail(IdUtils.parse(id))));
    }

    /**
     * 新增音乐
     * 此接口用于后台添加新的音乐曲目，创建成功后返回 201 状态码及新资源 Location 响应头，需具备音乐创建权限
     *
     * @param request 音乐创建参数（包含音频来源、标题、歌手、封面等信息）
     * @return HTTP 201 响应实体，携带 Location 响应头及新建音乐详情
     */
    @PostMapping
    @SaCheckPermission("blog:music:create")
    public ResponseEntity<Result<MusicAdminVO>> create(@Valid @RequestBody MusicCreateDTO request) {
        log.info("新增音乐");
        // 1. 新增音乐记录
        BlogMusic result = musicService.create(request);
        // 2. 构建新资源 Location 地址并返回 201 响应
        String location = "/api/v1/admin/music/" + result.getMusicId();
        return ResponseEntity.created(URI.create(location)).body(Result.ok(MusicAdminVO.from(result)));
    }

    /**
     * 根据 ID 更新音乐
     * 此接口用于后台修改指定音乐的音频绑定或元数据覆盖项，需具备音乐更新权限
     *
     * @param id 音乐主键 ID 字符串
     * @param request 音乐更新参数
     * @return 封装后的更新完成音乐详情对象
     */
    @PutMapping("/{id}")
    @SaCheckPermission("blog:music:update")
    public Result<MusicAdminVO> update(@PathVariable String id,
            @Valid @RequestBody MusicWriteDTO request) {
        log.info("更新音乐: id={}", id);
        return Result.ok(MusicAdminVO.from(musicService.update(IdUtils.parse(id), request)));
    }

    /**
     * 批量修改音乐展示状态
     * 此接口用于后台批量控制指定音乐曲目在前台播放器的上架与下架状态，需具备音乐更新权限
     *
     * @param body 批量二值状态变更参数（包含音乐 ID 列表与目标状态）
     * @return 统一成功响应，data 字段为空
     */
    @PutMapping("/batch-status")
    @SaCheckPermission("blog:music:update")
    public Result<Void> status(@Valid @RequestBody BatchBinaryStatusDTO body) {
        log.info("批量修改音乐状态: count={}, status={}", body.getIds().size(), body.getStatus());
        musicService.changeStatusBatch(body.getIds(), body.getStatus());
        return Result.ok(null);
    }

    /**
     * 批量删除音乐
     * 此接口用于后台批量移除指定的音乐曲目记录，需具备音乐删除权限
     *
     * @param body 批量删除参数（包含待删除的音乐 ID 列表）
     * @return 统一成功响应，data 字段为空
     */
    @PostMapping("/batch-delete")
    @SaCheckPermission("blog:music:delete")
    public Result<Void> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除音乐: count={}", body.getIds().size());
        musicService.deleteBatch(body.getIds());
        return Result.ok(null);
    }
}
