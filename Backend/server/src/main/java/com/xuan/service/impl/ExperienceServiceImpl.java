package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.CacheConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.dto.ExperienceCreateDTO;
import com.xuan.dto.ExperiencePublicQueryDTO;
import com.xuan.dto.ExperienceQueryDTO;
import com.xuan.dto.ExperienceWriteDTO;
import com.xuan.entity.CvExperience;
import com.xuan.enumeration.ManualOrderScope;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.mapper.ExperienceMapper;
import com.xuan.result.PageResult;
import com.xuan.service.IExperienceService;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.FileUrlUtils;
import com.xuan.utils.MarkdownUtils;
import com.xuan.utils.UrlUtils;
import com.xuan.vo.ExperiencePublicVO;
import com.xuan.vo.ManualOrderVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 个人经历服务实现类
 * 维护经历的展示状态和顺序，保存时同步更新标志图片与正文插图的引用。
 */
@Service
@RequiredArgsConstructor
public class ExperienceServiceImpl implements IExperienceService {

    /**
     * 手动排序服务，用于读取与保存全部经历的自定义展示顺序
     */
    private final ManualOrderService manualOrderService;

    /**
     * 经历数据访问接口
     */
    private final ExperienceMapper experienceMapper;

    /**
     * 后台权限守卫，用于校验全局后台管理权限与目标资源存在性
     */
    private final AdminGuard adminGuard;

    /**
     * 站内文件引用工具类，用于登记与清理经历标志及正文图片引用
     */
    private final FileUrlUtils fileUrls;

    /**
     * 分页查询对外展示的公开经历列表
     * 将 Markdown 正文渲染为安全 HTML 后写入公开经历缓存
     *
     * @param query 分页及经历类型筛选条件
     * @return 公开经历分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.EXPERIENCES,
            key = "'page:' + #p0.page + ':' + #p0.pageSize + ':' + (#p0.experienceType ?: '')",
            unless = "#result == null")
    public PageResult<ExperiencePublicVO> publicItems(ExperiencePublicQueryDTO query) {
        // 1. 按经历类型条件分页查询公开状态的经历记录
        Page<CvExperience> page = new Page<>(query.getPage(), query.getPageSize());
        IPage<CvExperience> rows = experienceMapper.resourcePage(page,
                ExperienceQueryDTO.builder().experienceType(query.getExperienceType()).build(), true);

        // 2. 转换为公开视图并将正文 Markdown 渲染为 HTML
        IPage<ExperiencePublicVO> result = rows.convert(row -> ExperiencePublicVO.builder()
                .experienceId(row.getExperienceId())
                .experienceType(row.getExperienceType())
                .title(row.getTitle())
                .subtitle(row.getSubtitle())
                .logoUrl(row.getLogoUrl())
                .startDate(row.getStartDate())
                .endDate(row.getEndDate())
                .sortOrder(row.getSortOrder())
                .htmlContent(MarkdownUtils.toHtml(row.getContent()))
                .build());
        return PageResult.from(result);
    }

    /**
     * 分页查询后台经历列表
     *
     * @param query 分页及筛选条件
     * @return 后台经历分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<CvExperience> listItems(ExperienceQueryDTO query) {
        adminGuard.requireAll("cv:experience:query");
        Page<CvExperience> page = new Page<>(query.getPage(), query.getPageSize());
        IPage<CvExperience> rows = experienceMapper.resourcePage(page, query, false);
        return PageResult.from(rows);
    }

    /**
     * 根据 ID 查询后台经历详情
     *
     * @param id 经历 ID
     * @return 经历详情实体
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public CvExperience detail(long id) {
        adminGuard.requireAll("cv:experience:query");
        return requireItem(experienceMapper.selectById(id));
    }

    /**
     * 新增经历并同步关联图片引用
     * 在同一事务内落库主记录并登记标志与正文中的站内图片引用，成功后清空公开经历缓存
     *
     * @param request 经历创建参数
     * @return 创建后的经历实体
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.CREATE, target = "cv:experience", permission = "cv:experience:create")
    @CacheEvict(cacheNames = CacheConstant.EXPERIENCES, allEntries = true)
    public CvExperience create(ExperienceCreateDTO request) {
        // 1. 校验标志链接格式与后台创建权限
        validate(request);
        adminGuard.requireAll("cv:experience:create");

        // 2. 组装允许创建的字段及初始展示状态并插入数据库
        CvExperience row = new CvExperience();
        assign(row, request);
        row.setStatus(request.getStatus());
        experienceMapper.insert(row);

        // 3. 同步标志与正文中的站内图片引用，再回查保存后的完整记录
        fileUrls.images("EXPERIENCE", row.getExperienceId(), row.getLogoUrl(), row.getContent());
        return experienceMapper.selectById(row.getExperienceId());
    }

    /**
     * 更新经历资料并同步关联图片引用
     * 仅替换允许编辑的字段并保留原有展示状态，成功后清空公开经历缓存
     *
     * @param id      经历 ID
     * @param request 经历更新参数
     * @return 更新后的经历实体
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPDATE, target = "cv:experience", permission = "cv:experience:update", targetIdArgument = 0)
    @CacheEvict(cacheNames = CacheConstant.EXPERIENCES, allEntries = true)
    public CvExperience update(long id, ExperienceWriteDTO request) {
        // 1. 校验标志链接格式、后台更新权限及目标记录存在性
        validate(request);
        CvExperience row = loadExperience(id, "update");

        // 2. 覆盖允许编辑的字段并保留原展示状态
        assign(row, request);
        experienceMapper.replace(row);

        // 3. 重新同步标志与正文中的站内图片引用，回查最新记录返回
        fileUrls.images("EXPERIENCE", row.getExperienceId(), row.getLogoUrl(), row.getContent());
        return experienceMapper.selectById(id);
    }

    /**
     * 批量删除经历并清理关联文件引用
     * 先校验全部目标经历均存在，再统一删除记录与文件引用，任一失败整批事务回滚
     *
     * @param items 选中的经历 ID 列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "cv:experience", permission = "cv:experience:delete")
    @CacheEvict(cacheNames = CacheConstant.EXPERIENCES, allEntries = true)
    public void deleteBatch(List<String> items) {
        // 1. 校验删除权限，解析 ID 列表并确认全部目标记录存在
        adminGuard.requireAll("cv:experience:delete");
        List<Long> ids = BatchUtils.ids(items);
        List<CvExperience> rows = experienceMapper.selectByIds(ids);
        BatchUtils.requireCount(ids, rows.size(), MessageConstant.PROFILE_NOT_FOUND);

        // 2. 逐条删除经历主记录并清理对应的站内图片引用
        for (CvExperience row : rows) {
            long id = row.getExperienceId();
            experienceMapper.deleteById(id);
            fileUrls.clear("EXPERIENCE", id);
        }
    }

    /**
     * 批量修改经历展示状态
     * 先校验全部目标经历存在，再仅对状态确有变更的记录执行更新
     *
     * @param items  选中的经历 ID 列表
     * @param status 目标展示状态
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "cv:experience", permission = "cv:experience:update")
    @CacheEvict(cacheNames = CacheConstant.EXPERIENCES, allEntries = true)
    public void changeStatusBatch(List<String> items, int status) {
        // 1. 校验更新权限，解析 ID 列表并确认全部目标记录存在
        adminGuard.requireAll("cv:experience:update");
        List<Long> ids = BatchUtils.ids(items);
        List<CvExperience> rows = experienceMapper.selectByIds(ids);
        BatchUtils.requireCount(ids, rows.size(), MessageConstant.PROFILE_NOT_FOUND);

        // 2. 仅更新状态发生变化的经历记录
        for (CvExperience row : rows) {
            if (row.getStatus() != status) {
                experienceMapper.updateStatus(row.getExperienceId(), status);
                row.setStatus(status);
            }
        }
    }

    /**
     * 查询全部经历的手动排序快照
     * 需同时具备经历查询与更新权限
     *
     * @return 按当前顺序排列的经历项列表
     */
    @Override
    public List<ManualOrderVO> manualOrder() {
        adminGuard.requireAll("cv:experience:query");
        adminGuard.requireAll("cv:experience:update");
        return manualOrderService.snapshot(ManualOrderScope.EXPERIENCE, null);
    }

    /**
     * 保存全部经历的自定义展示顺序
     * 提交的 ID 集合必须与当前全部经历严格一致，保存成功后清空公开经历缓存
     *
     * @param orderedIds 按新顺序排列的完整经历 ID 列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.SORT_ORDER, target = "cv:experience", permission = "cv:experience:update")
    @CacheEvict(cacheNames = CacheConstant.EXPERIENCES, allEntries = true)
    public void saveManualOrder(List<String> orderedIds) {
        adminGuard.requireAll("cv:experience:update");

        manualOrderService.save(ManualOrderScope.EXPERIENCE, null, orderedIds);
    }

    /**
     * 校验经历标志链接格式是否合法，不主动访问外部网络资源
     *
     * @param request 经历写入参数
     */
    private void validate(ExperienceWriteDTO request) {
        if (!UrlUtils.valid(request.getLogoUrl())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.INVALID_EXPERIENCE_MEDIA_URL);
        }
    }

    /**
     * 将允许编辑的请求字段填入经历实体，允许显式传入 null 清空对应列
     *
     * @param row     目标经历实体
     * @param request 经历写入参数
     */
    private void assign(CvExperience row, ExperienceWriteDTO request) {
        row.setExperienceType(request.getExperienceType());
        row.setTitle(request.getTitle());
        row.setSubtitle(request.getSubtitle());
        row.setLogoUrl(request.getLogoUrl());
        row.setContent(request.getContent());
        row.setStartDate(request.getStartDate());
        row.setEndDate(request.getEndDate());
        row.setSortOrder(request.getSortOrder());
    }

    /**
     * 校验全局后台操作权限后查询指定经历记录
     *
     * @param id        经历 ID
     * @param operation 操作权限后缀
     * @return 经历实体记录
     */
    private CvExperience loadExperience(long id, String operation) {
        return adminGuard.requireResource("cv:experience:" + operation, true,
                () -> experienceMapper.selectById(id), MessageConstant.PROFILE_NOT_FOUND);
    }

    /**
     * 确认经历记录存在，缺失时抛出 404（调用前须先完成权限校验）
     *
     * @param row 经历实体记录
     * @return 已确认存在的经历实体
     */
    private CvExperience requireItem(CvExperience row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND,
                    MessageConstant.PROFILE_NOT_FOUND);
        }
        return row;
    }
}
