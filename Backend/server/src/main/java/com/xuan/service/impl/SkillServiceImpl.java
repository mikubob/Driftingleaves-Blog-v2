package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.CacheConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.dto.KeywordStatusQueryDTO;
import com.xuan.dto.PageQueryDTO;
import com.xuan.dto.SkillCreateDTO;
import com.xuan.dto.SkillWriteDTO;
import com.xuan.entity.CvSkill;
import com.xuan.enumeration.ManualOrderScope;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.mapper.SkillMapper;
import com.xuan.result.PageResult;
import com.xuan.service.ISkillService;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.FileUrlUtils;
import com.xuan.utils.UrlUtils;
import com.xuan.vo.ManualOrderVO;
import com.xuan.vo.SkillPublicVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 技能服务实现类，提供公开展示和后台管理。
 * 写入技能时在同一事务内同步图标引用，成功后清除公开列表缓存。
 */
@Service
@RequiredArgsConstructor
public class SkillServiceImpl implements ISkillService {

    private final ManualOrderService manualOrderService;
    private final SkillMapper skillMapper;
    private final AdminGuard adminGuard;
    private final FileUrlUtils fileUrls;

    /**
     * 查询公开技能列表。
     *
     * @param query 分页及筛选条件
     * @return 公开技能分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.SKILLS,
            key = "'page:' + #p0.page + ':' + #p0.pageSize",
            unless = "#result == null")
    public PageResult<SkillPublicVO> publicItems(PageQueryDTO query) {
        Page<CvSkill> page = new Page<>(query.getPage(), query.getPageSize());
        IPage<CvSkill> rows = skillMapper.resourcePage(page, null, true);
        IPage<SkillPublicVO> result = rows.convert(row -> SkillPublicVO.builder()
                .skillId(row.getSkillId())
                .name(row.getName())
                .description(row.getDescription())
                .icon(row.getIcon())
                .sortOrder(row.getSortOrder())
                .build());
        return PageResult.from(result);
    }

    /**
     * 分页查询后台技能。
     *
     * @param query 分页及筛选条件
     * @return 后台技能分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<CvSkill> listItems(KeywordStatusQueryDTO query) {
        adminGuard.requireAll("cv:skill:query");
        Page<CvSkill> page = new Page<>(query.getPage(), query.getPageSize());
        IPage<CvSkill> rows = skillMapper.resourcePage(page, query, false);
        return PageResult.from(rows);
    }

    /**
     * 根据 ID 查询技能详情。
     *
     * @param id 技能 ID
     * @return 技能详情
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public CvSkill detail(long id) {
        adminGuard.requireAll("cv:skill:query");
        return requireItem(skillMapper.selectById(id));
    }

    /**
     * 新增技能并返回保存后的资料。
     *
     * @param request 技能写入参数
     * @return 创建后的技能
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.CREATE, target = "cv:skill", permission = "cv:skill:create")
    @CacheEvict(cacheNames = CacheConstant.SKILLS, allEntries = true)
    public CvSkill create(SkillCreateDTO request) {
        // 校验图标。
        validate(request);

        adminGuard.requireAll("cv:skill:create");

        // 保存技能和初始状态。
        CvSkill row = new CvSkill();
        assign(row, request);
        row.setStatus(request.getStatus());
        skillMapper.insert(row);

        // 同步图标引用，再回查保存后的资料。
        fileUrls.images("SKILL", row.getSkillId(), row.getIcon());
        return skillMapper.selectById(row.getSkillId());
    }

    /**
     * 更新技能。
     *
     * @param id 技能 ID
     * @param request 技能写入参数
     * @return 更新后的技能
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPDATE, target = "cv:skill", permission = "cv:skill:update", targetIdArgument = 0)
    @CacheEvict(cacheNames = CacheConstant.SKILLS, allEntries = true)
    public CvSkill update(long id, SkillWriteDTO request) {
        // 校验图标。
        validate(request);

        CvSkill row = loadSkill(id, "update");

        // 替换允许编辑的字段，保留当前状态。
        assign(row, request);
        skillMapper.replace(row);

        // 同步图标引用，再回查保存后的资料。
        fileUrls.images("SKILL", row.getSkillId(), row.getIcon());
        return skillMapper.selectById(id);
    }

    /**
     * 批量删除技能，先检查全部目标，任一失败则整批回滚。
     *
     * @param items 选中的记录 ID
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "cv:skill", permission = "cv:skill:delete")
    @CacheEvict(cacheNames = CacheConstant.SKILLS, allEntries = true)
    public void deleteBatch(List<String> items) {
        adminGuard.requireAll("cv:skill:delete");
        List<Long> ids = BatchUtils.ids(items);
        List<CvSkill> rows = skillMapper.selectByIds(ids);
        BatchUtils.requireCount(ids, rows.size(), MessageConstant.PROFILE_NOT_FOUND);

        // 全部校验通过后删除技能并清理文件引用。
        for (CvSkill row : rows) {
            long id = row.getSkillId();
            skillMapper.deleteById(id);
            fileUrls.clear("SKILL", id);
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
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "cv:skill", permission = "cv:skill:update")
    @CacheEvict(cacheNames = CacheConstant.SKILLS, allEntries = true)
    public void changeStatusBatch(List<String> items, int status) {
        adminGuard.requireAll("cv:skill:update");
        List<Long> ids = BatchUtils.ids(items);
        List<CvSkill> rows = skillMapper.selectByIds(ids);
        BatchUtils.requireCount(ids, rows.size(), MessageConstant.PROFILE_NOT_FOUND);

        // 只写入发生变化的状态。
        for (CvSkill row : rows) {
            if (row.getStatus() != status) {
                skillMapper.updateStatus(row.getSkillId(), status);
                row.setStatus(status);
            }
        }
    }

    /**
     * 查询全部技能的排序，需要查询与更新权限。
     *
     * @return 完整顺序
     */
    @Override
    public List<ManualOrderVO> manualOrder() {
        adminGuard.requireAll("cv:skill:query");
        adminGuard.requireAll("cv:skill:update");
        return manualOrderService.snapshot(ManualOrderScope.SKILL, null);
    }

    /**
     * 保存技能排序，提交的 ID 必须与当前范围完全一致。
     *
     * @param orderedIds 按新顺序排列的完整 ID 列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.SORT_ORDER, target = "cv:skill", permission = "cv:skill:update")
    @CacheEvict(cacheNames = CacheConstant.SKILLS, allEntries = true)
    public void saveManualOrder(List<String> orderedIds) {
        adminGuard.requireAll("cv:skill:update");

        manualOrderService.save(ManualOrderScope.SKILL, null, orderedIds);
    }

    /**
     * 校验图标，不访问外部资源。
     *
     * @param request 技能写入参数
     */
    private void validate(SkillWriteDTO request) {

        if (!UrlUtils.validIcon(request.getIcon())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.INVALID_PROFILE_ICON);
        }
    }

    /**
     * 填入允许修改的字段，NULL 也要写入数据库。
     *
     * @param row 技能记录
     * @param request 技能写入参数
     */
    private void assign(CvSkill row, SkillWriteDTO request) {
        row.setName(request.getName());
        row.setDescription(request.getDescription());
        row.setIcon(request.getIcon());
        row.setSortOrder(request.getSortOrder());
    }

    /**
     * 确认操作权限后读取目标记录。
     *
     * @param id 技能 ID
     * @param operation 操作权限后缀
     * @return 技能记录
     */
    private CvSkill loadSkill(long id, String operation) {
        return adminGuard.requireResource("cv:skill:" + operation, true,
                () -> skillMapper.selectById(id), MessageConstant.PROFILE_NOT_FOUND);
    }

    /**
     * 检查记录是否存在，调用前必须先通过权限校验。
     *
     * @param row 技能记录
     * @return 已确认存在的技能记录
     */
    private CvSkill requireItem(CvSkill row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND,
                    MessageConstant.PROFILE_NOT_FOUND);
        }
        return row;
    }
}
