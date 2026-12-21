package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xuan.annotation.OperationLog;
import com.xuan.annotation.TagCacheEvict;
import com.xuan.constant.CacheConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.dto.KeywordPageQueryDTO;
import com.xuan.dto.PageQueryDTO;
import com.xuan.dto.TagWriteDTO;
import com.xuan.entity.BlogTag;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.mapper.TagMapper;
import com.xuan.result.PageResult;
import com.xuan.service.ITagService;
import com.xuan.utils.BatchUtils;
import com.xuan.vo.TagPublicDetailVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * 标签服务实现类，管理标签和文章标签关联。
 * 删除标签时在同一事务内清理关联。
 */
@Service
@RequiredArgsConstructor
public class TagServiceImpl implements ITagService {

    private final TagMapper tagMapper;
    private final AdminGuard adminGuard;

    /**
     * 前台按 ID 升序取标签，不返回创建和修改时间。
     *
     * @param query 分页及筛选条件
     * @return 公开标签分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.TAGS,
            key = "'page:' + #p0.page + ':' + #p0.pageSize",
            unless = "#result == null")
    public PageResult<TagPublicDetailVO> publicTags(PageQueryDTO query) {
        Page<TagPublicDetailVO> pagination = new Page<>(query.getPage(), query.getPageSize());
        IPage<TagPublicDetailVO> result = tagMapper.publicPage(pagination, LocalDateTime.now(ZoneOffset.UTC));
        return PageResult.from(result);
    }

    /**
     * 根据 slug 查询标签及公开文章数，在同一个只读事务中读取，不增加文章阅读量。
     *
     * @param slug 标签路径标识
     * @return 公开标签详情
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.TAGS, key = "'detail:' + #p0", unless = "#result == null")
    public TagPublicDetailVO publicDetail(String slug) {
        TagPublicDetailVO value = tagMapper.publicBySlug(slug, LocalDateTime.now(ZoneOffset.UTC));
        if (value == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.TAG_NOT_FOUND);
        }
        return value;
    }

    /**
     * 分页查询后台标签，先检查后台入口和标签查询权限。
     *
     * @param query 分页及筛选条件
     * @return 后台标签分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<BlogTag> listTags(KeywordPageQueryDTO query) {
        adminGuard.requireScope("blog:tag:query");
        Page<BlogTag> pagination = new Page<>(query.getPage(), query.getPageSize());
        IPage<BlogTag> result = tagMapper.tagPage(pagination, query);
        return PageResult.from(result);
    }

    /**
     * 根据 ID 查询标签详情，在同一个只读事务中读取，标签不存在时返回 404。
     *
     * @param id 标签 ID
     * @return 标签详情
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public BlogTag detail(long id) {
        adminGuard.requireScope("blog:tag:query");
        return requireTag(tagMapper.selectById(id));
    }

    /**
     * 创建标签，保存或写日志失败时一起回滚。
     *
     * @param request 标签写入参数
     * @return 创建后的标签
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.CREATE, target = "blog:tag", permission = "blog:tag:create")
    @TagCacheEvict
    public BlogTag create(TagWriteDTO request) {
        adminGuard.requireScope("blog:tag:create");

        // 只写入允许创建的标签字段，保存后回查数据库生成的资料。
        BlogTag row = BlogTag.builder()
                .tagName(request.getTagName())
                .slug(request.getSlug())
                .build();
        tagMapper.insert(row);
        return tagMapper.selectById(row.getTagId());
    }

    /**
     * 更新标签资料，保留文章关联。
     *
     * @param id 标签 ID
     * @param request 标签写入参数
     * @return 更新后的标签
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPDATE, target = "blog:tag", permission = "blog:tag:update", targetIdArgument = 0)
    @TagCacheEvict
    public BlogTag update(long id, TagWriteDTO request) {
        BlogTag row = loadTag(id, "update");

        // 只更新名称和 slug，保留文章关联。
        tagMapper.updateTag(id, request.getTagName(), request.getSlug());

        // 回查保存结果。
        return tagMapper.selectById(id);
    }

    /**
     * 检查操作权限并读取标签。
     *
     * @param id 标签 ID
     * @param operation 操作权限后缀
     * @return 标签记录
     */
    private BlogTag loadTag(long id, String operation) {
        return adminGuard.requireResource("blog:tag:" + operation, false,
                () -> tagMapper.selectById(id), MessageConstant.TAG_NOT_FOUND);
    }

    /**
     * 确认标签存在，权限检查通过后才返回 404。
     *
     * @param row 标签记录
     * @return 已确认存在的标签记录
     */
    private BlogTag requireTag(BlogTag row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.TAG_NOT_FOUND);
        }
        return row;
    }

    /**
     * 批量删除标签，先检查全部目标，任一失败则整批回滚。
     *
     * @param items 选中的记录 ID
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:tag", permission = "blog:tag:delete")
    @TagCacheEvict
    public void deleteBatch(List<String> items) {
        List<Long> ids = BatchUtils.ids(items);
        adminGuard.requireScope("blog:tag:delete");
        BatchUtils.requireCount(ids, tagMapper.deleteByIds(ids), MessageConstant.TAG_NOT_FOUND);

        // 清理标签关联，保留文章和其他标签。
        tagMapper.deleteArticleTags(ids);
    }
}
