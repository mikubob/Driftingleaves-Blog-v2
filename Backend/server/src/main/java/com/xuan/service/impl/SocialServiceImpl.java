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
 * 社交链接服务实现类
 * 管理社交链接和展示顺序，链接与图标引用一起保存，提交后清理公开列表缓存。
 */
@Service
@RequiredArgsConstructor
public class SocialServiceImpl implements ISocialService {

    /**
     * 手动排序通用服务
     */
    private final ManualOrderService manualOrderService;

    /**
     * 社交链接数据访问层
     */
    private final SocialMapper socialMapper;

    /**
     * 后台访问与数据范围守卫
     */
    private final AdminGuard adminGuard;

    /**
     * 文件引用解析与同步工具类
     */
    private final FileUrlUtils fileUrls;

    /**
     * 查询前台公开社交链接列表
     * 仅返回启用状态的社交链接并缓存全量结果，隐藏后台审计字段。
     *
     * @return 公开社交链接列表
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
     * 分页查询后台社交链接列表
     * 需具备全站社交链接查询权限，支持关键词与状态筛选。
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
     * 根据 ID 查询后台社交链接详情
     * 需具备全站社交链接查询权限，记录不存在时抛出 404 异常。
     *
     * @param id 社交链接 ID
     * @return 社交链接详情实体
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public HomeSocialLink detail(long id) {
        adminGuard.requireAll("home:social:query");
        return requireItem(socialMapper.selectById(id));
    }

    /**
     * 新增社交链接记录
     * 校验图标与跳转地址格式及全站创建权限，在同一事务内写入数据并同步图标引用。
     *
     * @param request 社交链接创建参数
     * @return 保存并回查后的社交链接记录
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.CREATE, target = "home:social", permission = "home:social:create")
    @CacheEvict(cacheNames = CacheConstant.SOCIAL, allEntries = true)
    public HomeSocialLink create(SocialCreateDTO request) {
        // 1. 校验图标与跳转链接格式及后台创建权限
        validate(request);
        adminGuard.requireAll("home:social:create");

        // 2. 组装社交链接字段与初始状态并写入数据库
        HomeSocialLink row = new HomeSocialLink();
        assign(row, request);
        row.setStatus(request.getStatus());
        socialMapper.insert(row);

        // 3. 同步图标文件引用并回查保存后的完整记录
        fileUrls.images("SOCIAL", row.getSocialId(), row.getIcon());
        return socialMapper.selectById(row.getSocialId());
    }

    /**
     * 更新社交链接资料
     * 仅替换允许编辑的字段并保留当前状态，在同一事务内同步图标引用并清除公开缓存。
     *
     * @param id 目标社交链接 ID
     * @param request 社交链接写入参数
     * @return 更新并回查后的社交链接记录
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPDATE, target = "home:social", permission = "home:social:update", targetIdArgument = 0)
    @CacheEvict(cacheNames = CacheConstant.SOCIAL, allEntries = true)
    public HomeSocialLink update(long id, SocialWriteDTO request) {
        // 1. 校验图标与跳转链接格式，并核验更新权限及目标存在性
        validate(request);
        HomeSocialLink row = loadSocial(id, "update");

        // 2. 替换允许编辑的字段，保留原有启停状态
        assign(row, request);
        socialMapper.replace(row);

        // 3. 同步图标文件引用并回查最新记录
        fileUrls.images("SOCIAL", row.getSocialId(), row.getIcon());
        return socialMapper.selectById(id);
    }

    /**
     * 批量删除社交链接
     * 先检查全站删除权限及整批目标完整性，任一记录缺失则整批回滚，删除后清理对应文件引用。
     *
     * @param items 选中的社交链接 ID 字符串列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "home:social", permission = "home:social:delete")
    @CacheEvict(cacheNames = CacheConstant.SOCIAL, allEntries = true)
    public void deleteBatch(List<String> items) {
        // 1. 校验全站删除权限并确认整批目标均存在
        adminGuard.requireAll("home:social:delete");
        List<Long> ids = BatchUtils.ids(items);
        List<HomeSocialLink> rows = socialMapper.selectByIds(ids);
        BatchUtils.requireCount(ids, rows.size(), MessageConstant.PROFILE_NOT_FOUND);

        // 2. 逐条删除社交链接并清理对应的图标文件引用
        for (HomeSocialLink row : rows) {
            long id = row.getSocialId();
            socialMapper.deleteById(id);
            fileUrls.clear("SOCIAL", id);
        }
    }

    /**
     * 批量修改社交链接启停状态
     * 先校验全站更新权限和整批目标存在性，仅对状态实际变化的记录执行写入。
     *
     * @param items 选中的社交链接 ID 字符串列表
     * @param status 目标启停状态
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "home:social", permission = "home:social:update")
    @CacheEvict(cacheNames = CacheConstant.SOCIAL, allEntries = true)
    public void changeStatusBatch(List<String> items, int status) {
        // 1. 校验全站更新权限并确认整批目标均存在
        adminGuard.requireAll("home:social:update");
        List<Long> ids = BatchUtils.ids(items);
        List<HomeSocialLink> rows = socialMapper.selectByIds(ids);
        BatchUtils.requireCount(ids, rows.size(), MessageConstant.PROFILE_NOT_FOUND);

        // 2. 仅写入状态发生变化的社交链接记录
        for (HomeSocialLink row : rows) {
            if (row.getStatus() != status) {
                socialMapper.updateStatus(row.getSocialId(), status);
                row.setStatus(status);
            }
        }
    }

    /**
     * 查询全部社交链接的手动排序快照
     * 需要同时具备查询与更新两项全站权限。
     *
     * @return 按当前排序排列的完整社交链接顺序列表
     */
    @Override
    public List<ManualOrderVO> manualOrder() {
        adminGuard.requireAll("home:social:query");
        adminGuard.requireAll("home:social:update");
        return manualOrderService.snapshot(ManualOrderScope.SOCIAL, null);
    }

    /**
     * 保存社交链接的手动排序结果
     * 提交的 ID 列表必须与当前范围完全一致，保存成功后清除公开缓存。
     *
     * @param orderedIds 按新顺序排列的完整社交链接 ID 列表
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
     * 校验图标与跳转链接格式
     * 仅做本地合法性校验，不访问外部网络资源。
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
     * 将写入参数中的可编辑字段赋值到社交链接实体
     * 允许将可空字段显式置为 null 以覆盖数据库旧值。
     *
     * @param row 目标社交链接实体
     * @param request 社交链接写入参数
     */
    private void assign(HomeSocialLink row, SocialWriteDTO request) {
        row.setName(request.getName());
        row.setIcon(request.getIcon());
        row.setUrl(request.getUrl());
        row.setSortOrder(request.getSortOrder());
    }

    /**
     * 校验全站操作权限并加载目标社交链接记录
     * 先验证权限再检查存在性，避免未授权探测资源 ID。
     *
     * @param id 社交链接 ID
     * @param operation 操作权限后缀（如 update）
     * @return 已确认存在的社交链接记录
     */
    private HomeSocialLink loadSocial(long id, String operation) {
        return adminGuard.requireResource("home:social:" + operation, true,
                () -> socialMapper.selectById(id), MessageConstant.PROFILE_NOT_FOUND);
    }

    /**
     * 校验社交链接记录是否存在
     * 调用前须先完成权限校验，不存在时抛出 404 业务异常。
     *
     * @param row 数据库查询得到的社交链接记录
     * @return 已确认存在的社交链接实体
     */
    private HomeSocialLink requireItem(HomeSocialLink row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND,
                    MessageConstant.PROFILE_NOT_FOUND);
        }
        return row;
    }
}
