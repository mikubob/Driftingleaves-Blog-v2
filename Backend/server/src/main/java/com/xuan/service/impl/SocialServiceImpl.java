package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.CacheConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.dto.KeywordStatusQueryDTO;
import com.xuan.dto.SocialCreateDTO;
import com.xuan.dto.SocialWriteDTO;
import com.xuan.entity.HomeSocialLink;
import com.xuan.enumeration.ManualOrderScope;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.mapper.SocialMapper;
import com.xuan.result.PageResult;
import com.xuan.service.ISocialService;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.FileUrlUtils;
import com.xuan.utils.UrlUtils;
import com.xuan.vo.ManualOrderVO;
import com.xuan.vo.SocialPublicVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 社交链接服务实现类，提供公开展示和后台管理。
 * 写入社交链接时在同一事务内同步图标引用，成功后清除公开列表缓存。
 */
@Service
@RequiredArgsConstructor
public class SocialServiceImpl implements ISocialService {

    private final ManualOrderService manualOrderService;
    private final SocialMapper socialMapper;
    private final AdminGuard adminGuard;
    private final FileUrlUtils fileUrls;

    /**
     * 查询公开社交链接列表。
     *
     * @return 公开社交链接分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.SOCIAL, key = "'all'", unless = "#result == null")
    public List<SocialPublicVO> publicItems() {
        List<HomeSocialLink> links = socialMapper.publicItems();
        return links.stream().map(row -> SocialPublicVO.builder()
                .socialId(row.getSocialId())
                .name(row.getName())
                .icon(row.getIcon())
                .url(row.getUrl())
                .sortOrder(row.getSortOrder())
                .build()).toList();
    }

    /**
     * 分页查询后台社交链接。
     *
     * @param query 分页及筛选条件
     * @return 后台社交链接分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<HomeSocialLink> listItems(KeywordStatusQueryDTO query) {
        adminGuard.requireAll("home:social:query");
        Page<HomeSocialLink> page = new Page<>(query.getPage(), query.getPageSize());
        IPage<HomeSocialLink> rows = socialMapper.resourcePage(page, query, false);
        return PageResult.from(rows);
    }

    /**
     * 根据 ID 查询社交链接详情。
     *
     * @param id 社交链接 ID
     * @return 社交链接详情
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public HomeSocialLink detail(long id) {
        adminGuard.requireAll("home:social:query");
        return requireItem(socialMapper.selectById(id));
    }

    /**
     * 新增社交链接并返回保存后的资料。
     *
     * @param request 社交链接写入参数
     * @return 创建后的社交链接
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.CREATE, target = "home:social", permission = "home:social:create")
    @CacheEvict(cacheNames = CacheConstant.SOCIAL, allEntries = true)
    public HomeSocialLink create(SocialCreateDTO request) {
        // 校验图标和跳转地址。
        validate(request);

        adminGuard.requireAll("home:social:create");

        // 保存社交链接和初始状态。
        HomeSocialLink row = new HomeSocialLink();
        assign(row, request);
        row.setStatus(request.getStatus());
        socialMapper.insert(row);

        // 同步图标引用，再回查保存后的资料。
        fileUrls.images("SOCIAL", row.getSocialId(), row.getIcon());
        return socialMapper.selectById(row.getSocialId());
    }

    /**
     * 更新社交链接。
     *
     * @param id 社交链接 ID
     * @param request 社交链接写入参数
     * @return 更新后的社交链接
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPDATE, target = "home:social", permission = "home:social:update", targetIdArgument = 0)
    @CacheEvict(cacheNames = CacheConstant.SOCIAL, allEntries = true)
    public HomeSocialLink update(long id, SocialWriteDTO request) {
        // 校验图标和跳转地址。
        validate(request);

        HomeSocialLink row = loadSocial(id, "update");

        // 替换允许编辑的字段，保留当前状态。
        assign(row, request);
        socialMapper.replace(row);

        // 同步图标引用，再回查保存后的资料。
        fileUrls.images("SOCIAL", row.getSocialId(), row.getIcon());
        return socialMapper.selectById(id);
    }

    /**
     * 批量删除社交链接，先检查全部目标，任一失败则整批回滚。
     *
     * @param items 选中的记录 ID
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "home:social", permission = "home:social:delete")
    @CacheEvict(cacheNames = CacheConstant.SOCIAL, allEntries = true)
    public void deleteBatch(List<String> items) {
        adminGuard.requireAll("home:social:delete");
        List<Long> ids = BatchUtils.ids(items);
        List<HomeSocialLink> rows = socialMapper.selectByIds(ids);
        BatchUtils.requireCount(ids, rows.size(), MessageConstant.PROFILE_NOT_FOUND);

        // 全部校验通过后删除社交链接并清理文件引用。
        for (HomeSocialLink row : rows) {
            long id = row.getSocialId();
            socialMapper.deleteById(id);
            fileUrls.clear("SOCIAL", id);
        }
    }

    /**
     * 批量修改状态，先检查全部目标，再仅写状态。
     *
     * @param items 选中的记录 ID
     * @param status 目标状态
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "home:social", permission = "home:social:update")
    @CacheEvict(cacheNames = CacheConstant.SOCIAL, allEntries = true)
    public void changeStatusBatch(List<String> items, int status) {
        adminGuard.requireAll("home:social:update");
        List<Long> ids = BatchUtils.ids(items);
        List<HomeSocialLink> rows = socialMapper.selectByIds(ids);
        BatchUtils.requireCount(ids, rows.size(), MessageConstant.PROFILE_NOT_FOUND);

        // 只写入发生变化的状态。
        for (HomeSocialLink row : rows) {
            if (row.getStatus() != status) {
                socialMapper.updateStatus(row.getSocialId(), status);
                row.setStatus(status);
            }
        }
    }

    /**
     * 查询全部社交链接的排序，需要查询与更新权限。
     *
     * @return 完整顺序
     */
    @Override
    public List<ManualOrderVO> manualOrder() {
        adminGuard.requireAll("home:social:query");
        adminGuard.requireAll("home:social:update");
        return manualOrderService.snapshot(ManualOrderScope.SOCIAL, null);
    }

    /**
     * 保存社交链接排序，提交的 ID 必须与当前范围完全一致。
     *
     * @param orderedIds 按新顺序排列的完整 ID 列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.SORT_ORDER, target = "home:social", permission = "home:social:update")
    @CacheEvict(cacheNames = CacheConstant.SOCIAL, allEntries = true)
    public void saveManualOrder(List<String> orderedIds) {
        adminGuard.requireAll("home:social:update");

        manualOrderService.save(ManualOrderScope.SOCIAL, null, orderedIds);
    }

    /**
     * 校验图标和跳转地址，不访问外部资源。
     *
     * @param request 社交链接写入参数
     */
    private void validate(SocialWriteDTO request) {

        if (!UrlUtils.validIcon(request.getIcon())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.INVALID_PROFILE_ICON);
        }
        if (!UrlUtils.validSocial(request.getUrl())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.INVALID_SOCIAL_URL);
        }
    }

    /**
     * 填入允许修改的字段，NULL 也要写入数据库。
     *
     * @param row 社交链接记录
     * @param request 社交链接写入参数
     */
    private void assign(HomeSocialLink row, SocialWriteDTO request) {
        row.setName(request.getName());
        row.setIcon(request.getIcon());
        row.setUrl(request.getUrl());
        row.setSortOrder(request.getSortOrder());
    }

    /**
     * 确认操作权限后读取目标记录。
     *
     * @param id 社交链接 ID
     * @param operation 操作权限后缀
     * @return 社交链接记录
     */
    private HomeSocialLink loadSocial(long id, String operation) {
        return adminGuard.requireResource("home:social:" + operation, true,
                () -> socialMapper.selectById(id), MessageConstant.PROFILE_NOT_FOUND);
    }

    /**
     * 检查记录是否存在，调用前必须先通过权限校验。
     *
     * @param row 社交链接记录
     * @return 已确认存在的社交链接记录
     */
    private HomeSocialLink requireItem(HomeSocialLink row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND,
                    MessageConstant.PROFILE_NOT_FOUND);
        }
        return row;
    }
}
