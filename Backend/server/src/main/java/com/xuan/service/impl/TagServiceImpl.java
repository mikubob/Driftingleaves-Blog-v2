package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.ArticleMessages;
import com.xuan.constant.CacheNames;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.PermissionCodes;
import com.xuan.dto.BatchItemDTO;
import com.xuan.dto.PageQueryDTO;
import com.xuan.dto.TagQueryDTO;
import com.xuan.dto.TagWriteDTO;
import com.xuan.entity.BlogTag;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.TagMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.result.PageResult;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.ITagService;
import com.xuan.service.IUserService;
import com.xuan.session.SessionManager;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.RevisionUtils;
import com.xuan.utils.TokenUtils;
import com.xuan.vo.TagProfileVO;
import com.xuan.vo.TagPublicDetailVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * 标签服务实现类，管理标签和文章标签关联。
 * 保存文章时按 ID 升序给标签加共享锁。删除标签时先锁操作者再锁标签，在同一事务内清理关联。
 */
@Service
@RequiredArgsConstructor
public class TagServiceImpl extends ServiceImpl<TagMapper, BlogTag> implements ITagService {

    private final TagMapper tagMapper;
    private final UserMapper userMapper;
    private final IUserService userService;
    private final SessionManager sessionManager;
    private final AuthorizationProvider authorizationProvider;
    private final JsonMapper jsonMapper;

    /** 按 ID 升序给现有标签加共享锁，供文章事务核对新旧引用。 */
    @Override
    public Set<Long> lockExistingTagsForArticle(Collection<Long> tagIds) {
        Set<Long> lockedIds = new HashSet<>();
        for (long tagId : new TreeSet<>(tagIds)) {
            if (tagMapper.lockSharedById(tagId) != null) {
                lockedIds.add(tagId);
            }
        }
        return lockedIds;
    }

    /**
     * 前台按 ID 升序取标签，不返回创建和修改时间。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheNames.TAGS, key = "@publicCacheKeyGenerator.key(#root.methodName, #root.args)", unless = "#result == null")
    public PageResult<TagPublicDetailVO> publicTags(PageQueryDTO query) {
        Page<TagPublicDetailVO> pagination = new Page<>(query.getPage(), query.getPageSize());
        IPage<TagPublicDetailVO> result = tagMapper.publicPage(pagination, LocalDateTime.now(ZoneOffset.UTC));
        return PageResult.from(result);
    }

    /**
     * 根据slug查询标签及公开文章数，在同一个只读事务中读取，不增加文章阅读量。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheNames.TAGS, key = "@publicCacheKeyGenerator.key(#root.methodName, #root.args)", unless = "#result == null")
    public TagPublicDetailVO publicDetail(String slug) {
        TagPublicDetailVO value = tagMapper.publicBySlug(slug, LocalDateTime.now(ZoneOffset.UTC));
        if (value == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND, ArticleMessages.TAG_NOT_FOUND);
        }
        return value;
    }

    /**
     * 分页查询后台标签，先检查后台入口和标签查询权限。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<BlogTag> listTags(TagQueryDTO query) {
        requireAdmin("query");
        Page<BlogTag> pagination = new Page<>(query.getPage(), query.getPageSize());
        IPage<BlogTag> result = tagMapper.tagPage(pagination, query);
        return PageResult.from(result);
    }

    /**
     * 根据id查询标签详情及版本，在同一个只读事务中读取，标签不存在时返回 404。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public TagProfileVO detail(long id) {
        requireAdmin("query");
        BlogTag row = tagMapper.selectById(id);
        requireTag(row);
        return profile(row);
    }

    /**
     * 创建标签，锁住操作者后复核权限，保存或写日志失败时一起回滚。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.CREATE, target = "blog:tag", permission = "blog:tag:create")
    @Caching(evict = {
            @CacheEvict(cacheNames = CacheNames.ARTICLES, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.SEARCH, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.ARTICLE_DETAIL, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.ARCHIVES, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.RANKINGS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.TAGS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.AUTHORS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.STATISTICS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.RSS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.SITEMAP, allEntries = true)
    })
    public BlogTag create(TagWriteDTO request) {
        // 1. 锁住操作者，复核当前会话和创建权限。
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin("create");

        // 2. 只写入允许创建的标签字段，保存后回查数据库生成的资料。
        BlogTag row = BlogTag.builder()
                .tagName(request.getTagName())
                .slug(request.getSlug())
                .build();
        tagMapper.insert(row);
        return tagMapper.selectById(row.getTagId());
    }

    /**
     * 更新标签资料，锁后复核权限和版本，保留文章关联。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.UPDATE, target = "blog:tag", permission = "blog:tag:update", targetIdArgument = 0)
    @Caching(evict = {
            @CacheEvict(cacheNames = CacheNames.ARTICLES, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.SEARCH, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.ARTICLE_DETAIL, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.ARCHIVES, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.RANKINGS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.TAGS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.AUTHORS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.STATISTICS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.RSS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.SITEMAP, allEntries = true)
    })
    public TagProfileVO update(long id, TagWriteDTO request, String revision) {
        // 1. 先锁操作者再锁标签，等锁后复核权限和版本。
        BlogTag row = lockTag(id, "update");
        checkRevision(row, revision);

        // 2. 只更新名称和 slug，保留文章关联。
        row.setTagName(request.getTagName());
        row.setSlug(request.getSlug());
        tagMapper.updateById(row);

        // 3. 回查保存结果并生成新版本。
        BlogTag updated = tagMapper.selectById(id);
        return profile(updated);
    }

    /**
     * 锁住操作者和标签，等待标签锁后重新检查权限。
     */
    private BlogTag lockTag(long id, String operation) {
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin(operation);
        BlogTag row = tagMapper.lockById(id);
        requireAdmin(operation);
        return requireTag(row);
    }

    /**
     * 检查会话、后台入口和标签操作权限。标签全站共用，SELF 也可操作。
     */
    private void requireAdmin(String operation) {
        long actor = userService.requireCurrent();
        sessionManager.requireActive(sessionManager.currentToken(), actor);
        authorizationProvider.requireScope(actor, PermissionCodes.ADMIN_ACCESS);
        authorizationProvider.requireScope(actor, "blog:tag:" + operation);
    }

    /**
     * 确认标签存在，权限检查通过后才返回 404。
     */
    private BlogTag requireTag(BlogTag row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND, ArticleMessages.TAG_NOT_FOUND);
        }
        return row;
    }

    /**
     * 在标签锁内检查单个带引号的版本，不能用通配符跳过检查。
     */
    private void checkRevision(BlogTag row, String revision) {
        String currentRevision = profile(row).getRevision();
        RevisionUtils.check(currentRevision, revision, ArticleMessages.TAG_REVISION_CONFLICT);
    }

    /**
     * 根据标签业务字段生成详情版本，排除数据库维护的时间。
     */
    private TagProfileVO profile(BlogTag row) {
        String value = jsonMapper.writeValueAsString(List.of(row.getTagId(), row.getTagName(), row.getSlug()));
        String revision = "\"" + TokenUtils.digest(value) + "\"";
        return TagProfileVO.builder().tag(row).revision(revision).build();
    }

    /**
     * 批量删除标签，先加锁并检查全部目标，任一失败则整批回滚。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:tag", permission = "blog:tag:delete")
    @Caching(evict = {
            @CacheEvict(cacheNames = CacheNames.ARTICLES, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.SEARCH, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.ARTICLE_DETAIL, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.ARCHIVES, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.RANKINGS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.TAGS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.AUTHORS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.STATISTICS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.RSS, allEntries = true),
            @CacheEvict(cacheNames = CacheNames.SITEMAP, allEntries = true)
    })
    public void deleteBatch(List<BatchItemDTO> items) {
        // 1. 按id升序锁住标签，等锁后复核权限并检查版本。
        List<Long> lockedTagIds = new ArrayList<>();
        for (BatchItemDTO item : BatchUtils.sorted(items)) {
            long tagId = IdUtils.parse(item.getId());
            BlogTag tag = lockTag(tagId, "delete");
            checkRevision(tag, item.getRevision());
            lockedTagIds.add(tagId);
        }

        // 2. 先移除文章与这些标签的关联，再删标签，保留文章和其他标签。
        for (long tagId : lockedTagIds) {
            tagMapper.deleteArticleTags(tagId);
            tagMapper.deleteById(tagId);
        }
    }
}
