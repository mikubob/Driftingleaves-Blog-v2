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
 * 标签服务实现类
 * 查询和维护文章标签，删除时同步清理文章与标签的关联并使相关缓存失效。
 */
@Service
@RequiredArgsConstructor
public class TagServiceImpl implements ITagService {

    /**
     * 标签数据访问层
     */
    private final TagMapper tagMapper;

    /**
     * 后台访问与数据范围守卫
     */
    private final AdminGuard adminGuard;

    /**
     * 分页查询前台公开标签列表
     * 按标签 ID 升序返回并附带公开文章统计，隐藏后台审计字段并缓存分页结果。
     *
     * @param query 分页查询参数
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
     * 根据 slug 查询前台公开标签详情
     * 在同一只读事务中读取标签资料及公开文章数，不触发文章阅读量统计。
     *
     * @param slug 标签路径标识
     * @return 公开标签详情，不存在时抛出 404 业务异常
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.TAGS, key = "'detail:' + #p0", unless = "#result == null")
    public TagPublicDetailVO publicDetail(String slug) {
        // 1. 按 slug 与当前 UTC 时刻查询公开标签及可见文章数
        TagPublicDetailVO value = tagMapper.publicBySlug(slug, LocalDateTime.now(ZoneOffset.UTC));

        // 2. 标签不存在时返回 404
        if (value == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.TAG_NOT_FOUND);
        }
        return value;
    }

    /**
     * 分页查询后台标签列表
     * 在只读事务内先核验后台入口及标签查询权限，支持关键词筛选。
     *
     * @param query 分页与关键词筛选条件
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
     * 根据 ID 查询后台标签详情
     * 在只读事务中先校验权限，标签不存在时抛出 404 业务异常。
     *
     * @param id 标签 ID
     * @return 标签详情实体
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public BlogTag detail(long id) {
        adminGuard.requireScope("blog:tag:query");
        return requireTag(tagMapper.selectById(id));
    }

    /**
     * 创建标签
     * 写入失败或操作日志记录失败时事务整体回滚，成功后自动清除标签相关缓存。
     *
     * @param request 标签写入参数
     * @return 保存并回查审计时间后的标签实体
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.CREATE, target = "blog:tag", permission = "blog:tag:create")
    @TagCacheEvict
    public BlogTag create(TagWriteDTO request) {
        // 1. 校验后台标签创建权限
        adminGuard.requireScope("blog:tag:create");

        // 2. 组装允许创建的字段并写入数据库
        BlogTag row = BlogTag.builder()
                .tagName(request.getTagName())
                .slug(request.getSlug())
                .build();
        tagMapper.insert(row);

        // 3. 回查数据库生成的完整标签资料并返回
        return tagMapper.selectById(row.getTagId());
    }

    /**
     * 更新标签资料
     * 仅更新标签名称与路径标识，保留既有的文章标签关联关系并清除相关缓存。
     *
     * @param id 目标标签 ID
     * @param request 标签写入参数
     * @return 更新并回查后的标签实体
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPDATE, target = "blog:tag", permission = "blog:tag:update", targetIdArgument = 0)
    @TagCacheEvict
    public BlogTag update(long id, TagWriteDTO request) {
        // 1. 校验更新权限并确认目标标签存在
        BlogTag row = loadTag(id, "update");

        // 2. 仅更新标签名称和 slug，保留文章关联
        tagMapper.updateTag(id, request.getTagName(), request.getSlug());

        // 3. 回查更新后的最新标签资料
        return tagMapper.selectById(id);
    }

    /**
     * 校验操作权限并加载目标标签记录
     * 先检查权限再确认记录存在性，避免未授权探测资源 ID。
     *
     * @param id 标签 ID
     * @param operation 操作权限后缀（如 update）
     * @return 已确认存在的标签实体
     */
    private BlogTag loadTag(long id, String operation) {
        return adminGuard.requireResource("blog:tag:" + operation, false,
                () -> tagMapper.selectById(id), MessageConstant.TAG_NOT_FOUND);
    }

    /**
     * 确认标签记录存在
     * 调用前须先完成权限校验，不存在时抛出 404 业务异常。
     *
     * @param row 数据库查询得到的标签实体
     * @return 已确认存在的标签实体
     */
    private BlogTag requireTag(BlogTag row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.TAG_NOT_FOUND);
        }
        return row;
    }

    /**
     * 批量删除标签
     * 先解析并核验全部目标删除数量，任一记录缺失则整批回滚，随后同步清理文章标签关联表。
     *
     * @param items 选中的标签 ID 字符串列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:tag", permission = "blog:tag:delete")
    @TagCacheEvict
    public void deleteBatch(List<String> items) {
        // 1. 解析目标 ID 并校验后台标签删除权限
        List<Long> ids = BatchUtils.ids(items);
        adminGuard.requireScope("blog:tag:delete");

        // 2. 批量删除标签并核对删除条数，确保全部目标均存在
        BatchUtils.requireCount(ids, tagMapper.deleteByIds(ids), MessageConstant.TAG_NOT_FOUND);

        // 3. 清理文章与被删标签的关联记录，保留文章本身及其他标签
        tagMapper.deleteArticleTags(ids);
    }
}
