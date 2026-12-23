package com.xuan.controller.admin;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.annotation.RateLimit;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.HttpConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.constant.RateLimitConstant;
import com.xuan.dto.BatchIdsDTO;
import com.xuan.dto.FileQueryDTO;
import com.xuan.exception.BusinessException;
import com.xuan.handler.FileContent;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.IFileService;
import com.xuan.utils.IdUtils;
import com.xuan.vo.AudioMetadataVO;
import com.xuan.vo.BatchFileResultsVO;
import com.xuan.vo.FileVO;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.Part;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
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
import org.springframework.web.multipart.MultipartHttpServletRequest;

import java.io.IOException;
import java.net.URI;
import java.util.Collection;
import java.util.Map;

/**
 * 文件管理端前端控制器 - 提供后台文件管理相关的 REST API 接口
 * 包含文件分页查询、详情与音频元数据获取、音频重新解析、文件及公开展示图片上传、原文件与文章附件读取及批量删除等功能
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class FileController {

    private final IFileService fileService;

    /**
     * 分页查询文件列表
     * 此接口用于后台按类型、用途、关键词等条件分页检索已上传文件记录，需具备文件查询权限
     *
     * @param query 文件分页及条件查询参数
     * @return 封装后的文件分页结果
     */
    @GetMapping("/admin/files")
    @SaCheckPermission("blog:file:query")
    public Result<PageResult<FileVO>> list(@Valid @ModelAttribute FileQueryDTO query) {
        log.info("分页查询文件列表");
        return Result.ok(fileService.listFiles(query));
    }

    /**
     * 根据 ID 查询文件详情
     * 此接口用于后台获取指定文件的元信息、存储属性及访问信息，需具备文件查询权限
     *
     * @param fileId 文件主键 ID 字符串
     * @return 封装后的文件详情对象
     */
    @GetMapping("/admin/files/{fileId}")
    @SaCheckPermission("blog:file:query")
    public Result<FileVO> detail(@PathVariable String fileId) {
        log.info("根据 ID 查询文件详情: fileId={}", fileId);
        return Result.ok(fileService.detail(IdUtils.parse(fileId)));
    }

    /**
     * 查询音频文件元数据
     * 此接口用于后台读取指定音频文件的解析元数据（标题、歌手、封面、时长等），无缓存时返回默认值，需具备文件查询权限
     *
     * @param fileId 音频文件主键 ID 字符串
     * @return 封装后的音频元数据对象
     */
    @GetMapping("/admin/files/{fileId}/audio-metadata")
    @SaCheckPermission("blog:file:query")
    public Result<AudioMetadataVO> audioMetadata(@PathVariable String fileId) {
        log.info("查询音频元数据");
        return Result.ok(fileService.audioMetadata(IdUtils.parse(fileId)));
    }

    /**
     * 重新解析音频元数据
     * 此接口用于强制重新提取并刷新指定音频文件的元数据缓存，需同时具备文件查询与上传权限
     *
     * @param fileId 音频文件主键 ID 字符串
     * @return 封装后的最新音频元数据对象
     */
    @PostMapping("/admin/files/{fileId}/audio-metadata/reparse")
    @SaCheckPermission({"blog:file:query", "blog:file:upload"})
    public Result<AudioMetadataVO> reparse(@PathVariable String fileId) {
        log.info("重新解析音频元数据");
        return Result.ok(fileService.reparse(IdUtils.parse(fileId)));
    }

    /**
     * 上传后台管理文件
     * 此接口用于后台上传受控文件并保存文件记录，受用户维度限流保护，成功后返回 201 状态码及 Location 响应头，需具备文件上传权限
     *
     * @param file 上传的文件对象（表单字段名为 file）
     * @param usage 可选的文件使用场景标识
     * @param request 当前 HTTP 请求对象，用于校验 multipart 表单结构与请求体大小
     * @return HTTP 201 响应实体，携带 Location 响应头及新建文件详情
     * @throws ServletException 读取 multipart 分段信息失败时抛出
     * @throws IOException 读取上传文件流失败时抛出
     */
    @PostMapping(value = "/admin/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @SaCheckPermission("blog:file:upload")
    @RateLimit(value = RateLimitConstant.FILE_UPLOAD, limit = RateLimitConstant.FILE_UPLOAD_LIMIT,
            dimension = RateLimit.Dimension.USER)
    public ResponseEntity<Result<FileVO>> upload(@RequestParam("file") MultipartFile file,
            @RequestParam(value = "usage", required = false) String usage,
            HttpServletRequest request) throws ServletException, IOException {
        // 1. 校验上传表单字段数量与请求大小
        validateUpload(request);
        log.info("上传文件");
        // 2. 保存上传文件并持久化文件元数据
        FileVO value = fileService.upload(file, false, usage);
        // 3. 构建新资源 Location 地址并返回 201 响应
        String location = "/api/v1/admin/files/" + value.getFileId();
        return ResponseEntity.created(URI.create(location)).body(Result.ok(value));
    }

    /**
     * 上传公开展示图片
     * 此接口用于后台上传可直接公开访问的展示图片（如封面、头像等），受用户维度限流保护，需具备文件上传权限
     *
     * @param file 上传的图片文件对象（表单字段名为 file）
     * @param usage 可选的图片使用场景标识
     * @param request 当前 HTTP 请求对象，用于校验 multipart 表单结构与请求体大小
     * @return HTTP 201 响应实体，携带公开图片访问地址作为 Location 响应头及响应数据
     * @throws ServletException 读取 multipart 分段信息失败时抛出
     * @throws IOException 读取上传图片流失败时抛出
     */
    @PostMapping(value = "/admin/files/display-images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @SaCheckPermission("blog:file:upload")
    @RateLimit(value = RateLimitConstant.FILE_UPLOAD, limit = RateLimitConstant.FILE_UPLOAD_LIMIT,
            dimension = RateLimit.Dimension.USER)
    public ResponseEntity<Result<String>> uploadDisplayImage(@RequestParam("file") MultipartFile file,
            @RequestParam(value = "usage", required = false) String usage,
            HttpServletRequest request) throws ServletException, IOException {
        // 1. 校验上传表单字段数量与请求大小
        validateUpload(request);
        log.info("上传公开展示图片");
        // 2. 上传公开展示图片并生成公开访问地址
        String url = fileService.uploadDisplayImage(file, usage).toString();
        // 3. 以公开访问地址作为 Location 返回 201 响应
        return ResponseEntity.created(URI.create(url)).body(Result.ok(url));
    }

    /**
     * 读取原文件内容流
     * 此接口用于后台预览或加载指定原文件的二进制内容，支持按 HTTP Range 字节范围断点传输，需具备文件查询权限
     *
     * @param fileId 文件主键 ID 字符串
     * @param request 当前 HTTP 请求对象，用于解析可选的 Range 字节范围请求头
     * @param response 当前 HTTP 响应对象，用于以内联方式写出完整文件或指定字节区间
     * @throws IOException 文件读取或响应流传输中断时抛出
     */
    @GetMapping("/admin/files/{fileId}/content")
    @SaCheckPermission("blog:file:query")
    public void original(@PathVariable String fileId,
            HttpServletRequest request, HttpServletResponse response) throws IOException {
        log.info("读取原文件内容: fileId={}", fileId);
        // 1. 解析文件 ID 并加载原文件内容句柄
        FileContent content = fileService.original(IdUtils.parse(fileId));
        // 2. 将文件内容按完整或 Range 区间内联写入响应流
        content.writeInline(request, response);
    }

    /**
     * 批量删除文件
     * 此接口用于后台批量删除指定文件记录及底层存储对象，并返回逐项删除执行结果，需具备文件删除权限
     *
     * @param body 批量删除参数（包含待删除的文件 ID 列表）
     * @return 封装后的批量文件删除明细结果对象
     */
    @PostMapping("/admin/files/batch-delete")
    @SaCheckPermission("blog:file:delete")
    public Result<BatchFileResultsVO> delete(@Valid @RequestBody BatchIdsDTO body) {
        log.info("批量删除文件: count={}", body.getIds().size());
        return Result.ok(fileService.deleteBatch(body.getIds()));
    }

    /**
     * 读取后台文章附件内容流
     * 此接口用于后台文章编辑或预览时读取文章关联附件的二进制内容，支持字节范围传输，需同时具备文章与文件查询权限
     *
     * @param articleId 文章主键 ID 字符串
     * @param fileId 附件文件主键 ID 字符串
     * @param request 当前 HTTP 请求对象，用于解析可选的 Range 字节范围请求头
     * @param response 当前 HTTP 响应对象，用于以内联方式写出完整附件或指定字节区间
     * @throws IOException 附件读取或响应流传输中断时抛出
     */
    @GetMapping("/admin/articles/{articleId}/files/{fileId}/content")
    @SaCheckPermission({"blog:article:query", "blog:file:query"})
    public void attachment(@PathVariable String articleId, @PathVariable String fileId,
            HttpServletRequest request, HttpServletResponse response) throws IOException {
        log.info("读取后台文章附件: articleId={}, fileId={}", articleId, fileId);
        // 1. 解析文章与文件 ID 并按后台权限加载附件内容句柄
        FileContent content = fileService.attachment(IdUtils.parse(articleId), IdUtils.parse(fileId), true);
        // 2. 将附件内容按完整或 Range 区间内联写入响应流
        content.writeInline(request, response);
    }

    /**
     * 校验文件上传请求格式与大小限制
     * 此辅助方法用于限制上传请求只包含单个 file 文件分段及可选的 usage 字段，防止多余查询串或超大请求体进入业务层
     *
     * @param request 当前待校验的 HTTP 上传请求对象
     * @throws ServletException 读取请求 multipart 分段集合失败时抛出
     * @throws IOException 解析上传请求流失败时抛出
     */
    private static void validateUpload(HttpServletRequest request) throws ServletException, IOException {
        // 1. 检查上传大小和查询串
        if (request.getContentLengthLong() > HttpConstant.MAX_UPLOAD_REQUEST_BYTES) {
            throw new BusinessException(HttpStatus.CONTENT_TOO_LARGE.value(), ErrorCodeConstant.PAYLOAD_TOO_LARGE,
                    MessageConstant.UPLOAD_REQUEST_TOO_LARGE);
        }
        if (request.getQueryString() != null
                || !(request instanceof MultipartHttpServletRequest multipart)
                || multipart.getMultiFileMap().size() != 1
                || multipart.getFiles("file").size() != 1) {
            throw invalidFileRequest();
        }

        // 2. 核对表单字段及其取值数量
        Map<String, String[]> parameters = multipart.getParameterMap();
        if (!parameters.isEmpty()
                && (parameters.size() != 1 || !parameters.containsKey("usage") || parameters.get("usage").length != 1)) {
            throw invalidFileRequest();
        }

        // 3. 检查上传分段是否符合约定
        Collection<Part> parts = request.getParts();
        if (!parts.isEmpty()) {
            boolean unexpectedPart = parts.size() != 1 + parameters.size() || parts.stream().anyMatch(part ->
                    part.getSubmittedFileName() == null
                            ? !"usage".equals(part.getName())
                            : !"file".equals(part.getName()));
            if (unexpectedPart) {
                throw invalidFileRequest();
            }
        }
    }

    /**
     * 构造统一的非法文件上传请求异常
     * 此辅助方法用于返回脱敏后的 400 参数校验异常，避免在错误响应中泄露文件名、存储路径或多余字段内容
     *
     * @return 带有统一错误码与提示文案的业务异常对象
     */
    private static BusinessException invalidFileRequest() {
        return new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                MessageConstant.INVALID_UPLOAD_REQUEST);
    }
}
