package com.xuan.controller.mobile;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.xuan.annotation.RateLimit;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.FileMessages;
import com.xuan.constant.HttpConstants;
import com.xuan.constant.RateLimitDefaults;
import com.xuan.dto.AdminArticleQueryDTO;
import com.xuan.dto.ArticleWriteDTO;
import com.xuan.dto.BatchStatusDTO;
import com.xuan.dto.CategoryQueryDTO;
import com.xuan.dto.TagQueryDTO;
import com.xuan.entity.BlogCategory;
import com.xuan.entity.BlogTag;
import com.xuan.exception.BusinessException;
import com.xuan.result.PageResult;
import com.xuan.result.Result;
import com.xuan.service.IArticleService;
import com.xuan.service.ICategoryService;
import com.xuan.service.IFileService;
import com.xuan.service.ITagService;
import com.xuan.utils.FileResponseUtils;
import com.xuan.utils.IdUtils;
import com.xuan.vo.ArticleAdminDetailVO;
import com.xuan.vo.ArticleAdminVO;
import com.xuan.vo.ArticleProfileVO;
import com.xuan.vo.BatchVersionsVO;
import com.xuan.vo.FileVO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URI;

/** 查询、编辑和发布手机后台文章，上传并预览文章插图。 */
@RestController
@RequestMapping("/mobile-admin")
@RequiredArgsConstructor
public class MobileArticleController {

    private final IArticleService articleService;
    private final ICategoryService categoryService;
    private final IFileService fileService;
    private final ITagService tagService;

    /** 按当前账号范围分页查询文章。 */
    @GetMapping("/articles")
    @SaCheckPermission("blog:article:query")
    public Result<PageResult<ArticleAdminVO>> list(@Valid @ModelAttribute AdminArticleQueryDTO query) {
        return Result.ok(articleService.adminArticles(query));
    }

    /** 查询文章全文和用于保存的版本。 */
    @GetMapping("/articles/{articleId}")
    @SaCheckPermission("blog:article:query")
    public ResponseEntity<Result<ArticleAdminDetailVO>> detail(@PathVariable String articleId) {
        return profileResponse(ResponseEntity.ok(), articleService.detail(IdUtils.parse(articleId)));
    }

    /** 创建草稿并返回文章地址和版本。 */
    @PostMapping("/articles")
    @SaCheckPermission("blog:article:create")
    public ResponseEntity<Result<ArticleAdminDetailVO>> create(@Valid @RequestBody ArticleWriteDTO body) {
        ArticleProfileVO profile = articleService.create(body);
        URI location = URI.create("/api/v1/mobile-admin/articles/" + profile.getArticle().getArticleId());
        return profileResponse(ResponseEntity.created(location), profile);
    }

    /** 按原版本完整保存文章，更新线上文章仍需发布权限。 */
    @PutMapping("/articles/{articleId}")
    @SaCheckPermission("blog:article:update")
    public ResponseEntity<Result<ArticleAdminDetailVO>> update(@PathVariable String articleId,
            @Validated(ArticleWriteDTO.Replace.class) @RequestBody ArticleWriteDTO body,
            @RequestHeader(value = HttpConstants.HEADER_IF_REVISION, required = false) String revision) {
        ArticleProfileVO profile = articleService.update(IdUtils.parse(articleId), body, revision);
        return profileResponse(ResponseEntity.ok(), profile);
    }

    /** 按每篇文章的版本发布或下架，任一失败则整批回滚。 */
    @PutMapping("/articles/batch-status")
    @SaCheckPermission("blog:article:publish")
    public Result<BatchVersionsVO> status(@Valid @RequestBody BatchStatusDTO body) {
        return Result.ok(articleService.changeStatusBatch(body.getItems(), body.getStatus()));
    }

    /** 上传普通文章插图或封面，正文保存后建立文章引用。 */
    @PostMapping(value = "/article-images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @SaCheckPermission("blog:file:upload")
    @RateLimit(value = RateLimitDefaults.FILE_UPLOAD, limit = RateLimitDefaults.FILE_UPLOAD_LIMIT,
            dimension = RateLimit.Dimension.USER)
    public ResponseEntity<Result<FileVO>> uploadImage(@RequestParam("file") MultipartFile file,
            @RequestParam("usage") String usage) {
        if (!"ARTICLE_IMAGE".equals(usage) && !"ARTICLE_COVER".equals(usage)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, FileMessages.INVALID_MOBILE_IMAGE_USAGE);
        }
        FileVO uploaded = fileService.upload(file, false, usage);
        return ResponseEntity.status(201).body(Result.ok(uploaded));
    }

    /** 读取已引用的附件，检查文章和文件各自的查询范围。 */
    @GetMapping("/articles/{articleId}/files/{fileId}/content")
    @SaCheckPermission({"blog:article:query", "blog:file:query"})
    public void attachment(@PathVariable String articleId, @PathVariable String fileId,
            HttpServletRequest request, HttpServletResponse response) throws IOException {
        var content = fileService.attachment(IdUtils.parse(articleId), IdUtils.parse(fileId), true);
        FileResponseUtils.inline(content, request, response);
    }

    /** 分页查询编辑可选分类。 */
    @GetMapping("/categories")
    @SaCheckPermission("blog:category:query")
    public Result<PageResult<BlogCategory>> categories(@Valid @ModelAttribute CategoryQueryDTO query) {
        return Result.ok(categoryService.listCategories(query));
    }

    /** 分页查询编辑可选标签。 */
    @GetMapping("/tags")
    @SaCheckPermission("blog:tag:query")
    public Result<PageResult<BlogTag>> tags(@Valid @ModelAttribute TagQueryDTO query) {
        return Result.ok(tagService.listTags(query));
    }

    /** 将文章版本随响应头返回。 */
    private ResponseEntity<Result<ArticleAdminDetailVO>> profileResponse(
            ResponseEntity.BodyBuilder response, ArticleProfileVO profile) {
        return response.header(HttpConstants.HEADER_X_REVISION, profile.getRevision())
                .body(Result.ok(profile.getArticle()));
    }
}
