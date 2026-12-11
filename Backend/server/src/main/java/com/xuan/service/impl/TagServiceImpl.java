package com.xuan.service.impl;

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
 * 标签字典和成功日志一起提交，删除只清理关联，不删除文章。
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

    /** 按id升序锁住仍存在的标签，调用方根据返回的id检查新旧引用。 */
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
        return PageResult.from(tagMapper.publicPage(new Page<>(query.getPage(), query.getPageSize()),
                LocalDateTime.now(ZoneOffset.UTC)));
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
     * 先检查后台和标签查询权限，再按名称查找，不按当前作者缩小范围。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<BlogTag> listTags(TagQueryDTO query) {
        requireAdmin("query");
        return PageResult.from(tagMapper.tagPage(new Page<>(query.getPage(), query.getPageSize()), query));
    }

    /**
     * 根据id查询标签详情及版本，在同一个只读事务中读取，标签不存在时返回 404。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public TagProfileVO detail(long id) {
        requireAdmin("query");
        return profile(requireTag(tagMapper.selectById(id)));
    }

    /**
     * 锁住操作者后重新检查权限，只写名称和 slug，时间由数据库填写。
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
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin("create");
        BlogTag row = BlogTag.builder()
                .tagName(request.getTagName())
                .slug(request.getSlug())
                .build();
        tagMapper.insert(row);
        return tagMapper.selectById(row.getTagId());
    }

    /**
     * 锁住标签并核对版本后替换资料，原来的文章关联保留。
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
        BlogTag row = lockTag(id, "update");
        checkRevision(row, revision);
        row.setTagName(request.getTagName());
        row.setSlug(request.getSlug());
        tagMapper.updateById(row);
        return profile(tagMapper.selectById(id));
    }

    /**
     * 先锁操作者、检查权限，再锁标签；等待结束后还要重新检查权限。
     */
    private BlogTag lockTag(long id, String operation) {
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin(operation);
        BlogTag row = tagMapper.lockById(id);
        requireAdmin(operation);
        return requireTag(row);
    }

    /**
     * 字典没有“本人标签”，SELF 也允许操作，但后台入口和业务权限缺一不可。
     */
    private void requireAdmin(String operation) {
        long actor = userService.requireCurrent();
        sessionManager.requireActive(sessionManager.currentToken(), actor);
        authorizationProvider.requireScope(actor, PermissionCodes.ADMIN_ACCESS);
        authorizationProvider.requireScope(actor, "blog:tag:" + operation);
    }

    /**
     * 权限检查通过后，再把没查到的标签报成 404。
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
        RevisionUtils.check(profile(row).getRevision(), revision, ArticleMessages.TAG_REVISION_CONFLICT);
    }

    /**
     * 版本只包含 ID、名称和 slug，排除数据库维护的时间。
     */
    private TagProfileVO profile(BlogTag row) {
        String value = jsonMapper.writeValueAsString(List.of(row.getTagId(), row.getTagName(), row.getSlug()));
        return TagProfileVO.builder().tag(row).revision("\"" + TokenUtils.digest(value) + "\"").build();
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
