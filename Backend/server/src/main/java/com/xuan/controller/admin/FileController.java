package com.xuan.controller.admin;

import java.net.URI;
import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.annotation.RateLimit;
import com.xuan.constant.RateLimitConstant;
import com.xuan.dto.BatchIdsDTO;
import com.xuan.dto.FileQueryDTO;
import com.xuan.model.FileContent;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.IFileService;
import com.xuan.handle.FileResponseWriter;
import com.xuan.utils.IdUtils;
import com.xuan.vo.AudioMetadataVO;
import com.xuan.vo.BatchFileResultsVO;
import com.xuan.vo.FileVO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

/**
 * 管理端文件接口
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class FileController {

    private final IFileService fileService;

    /**
     * 分页查询文件列表
     *
     * @param query 查询参数
     * @return 文件分页结果
     */
    @GetMapping("/admin/files")
    @SaCheckPermission("blog:file:query")
    public Result<PageResult<FileVO>> list(@Valid @ModelAttribute FileQueryDTO query) {
        log.info("分页查询文件列表");
        PageResult<FileVO> pageResult = fileService.listFiles(query);
        return Result.ok(pageResult);
    }

    /**
     * 根据 ID 查询文件详情
     *
     * @param fileId 文件 ID
     * @return 文件详情
     */
    @GetMapping("/admin/files/{fileId}")
    @SaCheckPermission("blog:file:query")
    public Result<FileVO> detail(@PathVariable String fileId) {
        log.info("根据 ID 查询文件详情: fileId={}", fileId);
        FileVO file = fileService.detail(IdUtils.parse(fileId));
        return Result.ok(file);
    }

    /**
     * 查询音频元数据，无缓存时返回默认值
     *
     * @param fileId 文件 ID
     * @return 音频元数据
     */
    @GetMapping("/admin/files/{fileId}/audio-metadata")
    @SaCheckPermission("blog:file:query")
    public Result<AudioMetadataVO> audioMetadata(@PathVariable String fileId) {
        log.info("查询音频元数据");
        return Result.ok(fileService.audioMetadata(IdUtils.parse(fileId)));
    }

    /**
     * 重新解析音频元数据
     *
     * @param fileId 文件 ID
     * @return 更新后的音频元数据
     */
    @PostMapping("/admin/files/{fileId}/audio-metadata/reparse")
    @SaCheckPermission({"blog:file:query", "blog:file:upload"})
    public Result<AudioMetadataVO> reparse(@PathVariable String fileId) {
        log.info("重新解析音频元数据");
        return Result.ok(fileService.reparse(IdUtils.parse(fileId)));
    }

    /**
     * 上传文件
     *
     * @param file 上传文件
     * @param usage 使用场景标识
     * @return 201 响应及文件资料
     */
    @PostMapping(value = "/admin/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @SaCheckPermission("blog:file:upload")
    @RateLimit(value = RateLimitConstant.FILE_UPLOAD, limit = RateLimitConstant.FILE_UPLOAD_LIMIT,
            dimension = RateLimit.Dimension.USER)
    public ResponseEntity<Result<FileVO>> upload(@RequestParam("file") MultipartFile file,
            @RequestParam(value = "usage", required = false) String usage) {
        log.info("上传文件");
        FileVO value = fileService.upload(file, false, usage);
        String location = "/api/v1/admin/files/" + value.getFileId();
        return ResponseEntity.created(URI.create(location)).body(Result.ok(value));
    }

    /**
     * 上传公开展示图片
     *
     * @param file 上传图片文件
     * @param usage 使用场景标识
     * @return 201 响应及公开展示地址
     */
    @PostMapping(value = "/admin/files/display-images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @SaCheckPermission("blog:file:upload")
    @RateLimit(value = RateLimitConstant.FILE_UPLOAD, limit = RateLimitConstant.FILE_UPLOAD_LIMIT,
            dimension = RateLimit.Dimension.USER)
    public ResponseEntity<Result<String>> uploadDisplayImage(@RequestParam("file") MultipartFile file,
            @RequestParam(value = "usage", required = false) String usage) {
        log.info("上传公开展示图片");
        String url = fileService.uploadDisplayImage(file, usage).toString();
        return ResponseEntity.created(URI.create(url)).body(Result.ok(url));
    }

    /**
     * 读取原文件内容
     *
     * @param fileId 文件 ID
     * @param request 读取可选的字节范围
     * @param response 写入完整文件或单个区间
     * @throws IOException 传输中断
     */
    @GetMapping("/admin/files/{fileId}/content")
    @SaCheckPermission("blog:file:query")
    public void original(@PathVariable String fileId,
            HttpServletRequest request, HttpServletResponse response) throws IOException {
        log.info("读取原文件内容: fileId={}", fileId);
        FileContent content = fileService.original(IdUtils.parse(fileId));
        FileResponseWriter.inline(content, request, response);
    }

    /**
     * 批量删除文件
     *
     * @param body 批量删除参数
     * @return 批量删除结果
     */
    @PostMapping("/admin/files/batch-delete")
    @SaCheckPermission("blog:file:delete")
    public Result<BatchFileResultsVO> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除文件: count={}", body.getIds().size());
        BatchFileResultsVO result = fileService.deleteBatch(body.getIds());
        return Result.ok(result);
    }

    /**
     * 读取后台文章附件内容
     *
     * @param articleId 文章 ID
     * @param fileId 文件 ID
     * @param request 读取可选的字节范围
     * @param response 写入完整文件或单个区间
     * @throws IOException 传输中断
     */
    @GetMapping("/admin/articles/{articleId}/files/{fileId}/content")
    @SaCheckPermission({"blog:article:query", "blog:file:query"})
    public void attachment(@PathVariable String articleId, @PathVariable String fileId,
            HttpServletRequest request, HttpServletResponse response) throws IOException {
        log.info("读取后台文章附件: articleId={}, fileId={}", articleId, fileId);
        FileContent content = fileService.attachment(IdUtils.parse(articleId), IdUtils.parse(fileId), true);
        FileResponseWriter.inline(content, request, response);
    }
}
