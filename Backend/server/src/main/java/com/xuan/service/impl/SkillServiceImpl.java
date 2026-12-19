package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.CacheConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.dto.DisplayQueryDTO;
import com.xuan.dto.SkillCreateDTO;
import com.xuan.dto.SkillWriteDTO;
import com.xuan.entity.CvSkill;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.ManualOrderScope;
import com.xuan.mapper.SkillMapper;
import com.xuan.model.ManualOrderRow;
import com.xuan.result.PageResult;
import com.xuan.security.AdminGuard;
import com.xuan.service.ISkillService;
import com.xuan.service.ManualOrderService;
import com.xuan.support.FileReferences;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.UrlUtils;
import com.xuan.vo.SkillPublicVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * 技能服务实现类，提供公开展示和后台管理。
 * 写入技能时在同一事务内同步图标引用，成功后清除公开列表缓存。
 */
@Service
@RequiredArgsConstructor
public class SkillServiceImpl extends ServiceImpl<SkillMapper, CvSkill> implements ISkillService {

    private final ManualOrderService manualOrderService;
    private final SkillMapper skillMapper;
    private final AdminGuard adminGuard;
    private final FileReferences fileReferences;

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
    public PageResult<SkillPublicVO> publicItems(DisplayQueryDTO query) {
        Page<CvSkill> page = new Page<>(query.getPage(), query.getPageSize());
        IPage<CvSkill> rows = skillMapper.resourcePage(page, query, true);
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
    public PageResult<CvSkill> listItems(DisplayQueryDTO query) {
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
        CvSkill row = requireItem(skillMapper.selectById(id));
        return row;
    }

    /**
     * 新增技能并返回保存后的资料。
     *
     * @param request 技能写入参数
     * @return 创建后的技能
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.CREATE, target = "cv:skill", permission = "cv:skill:create")
    @CacheEvict(cacheNames = CacheConstant.SKILLS, allEntries = true)
    public CvSkill create(SkillCreateDTO request) {
        // 1. 校验图标。
        validate(request);

        // 2. 锁住操作者后复核新增权限。
        adminGuard.lockActorAndRequireAll("cv:skill:create");

        // 3. 保存技能和初始状态。
        CvSkill row = new CvSkill();
        assign(row, request);
        row.setStatus(request.getStatus());
        skillMapper.insert(row);

        // 4. 同步图标引用，再回查保存后的资料。
        fileReferences.images("SKILL", row.getSkillId(), row.getIcon());
        CvSkill saved = skillMapper.selectById(row.getSkillId());
        return saved;
    }

    /**
     * 更新技能。
     *
     * @param id 技能 ID
     * @param request 技能写入参数
     * @return 更新后的技能
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.UPDATE, target = "cv:skill", permission = "cv:skill:update", targetIdArgument = 0)
    @CacheEvict(cacheNames = CacheConstant.SKILLS, allEntries = true)
    public CvSkill update(long id, SkillWriteDTO request) {
        // 1. 校验图标。
        validate(request);

        // 2. 依次锁住操作者和技能，复核权限。
        CvSkill row = lockSkill(id, "update");

        // 3. 替换允许编辑的字段，保留当前状态。
        assign(row, request);
        skillMapper.replace(row);

        // 4. 同步图标引用，再回查保存后的资料。
        fileReferences.images("SKILL", row.getSkillId(), row.getIcon());
        CvSkill saved = skillMapper.selectById(id);
        return saved;
    }

    /**
     * 批量删除技能，先加锁并检查全部目标，任一失败则整批回滚。
     *
     * @param items 选中的记录 ID
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "cv:skill", permission = "cv:skill:delete")
    @CacheEvict(cacheNames = CacheConstant.SKILLS, allEntries = true)
    public void deleteBatch(List<String> items) {
        // 1. 按 ID 升序加锁，逐条复核删除权限。
        List<CvSkill> rows = lockBatch(items, "delete");

        // 2. 全部校验通过后删除技能并清理文件引用。
        for (CvSkill row : rows) {
            long id = row.getSkillId();
            skillMapper.deleteById(id);
            fileReferences.clear("SKILL", id);
        }
    }

    /**
     * 批量修改状态，先检查全部目标，再仅写状态。
     *
     * @param items 选中的记录 ID
     * @param status 目标状态
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "cv:skill", permission = "cv:skill:update")
    @CacheEvict(cacheNames = CacheConstant.SKILLS, allEntries = true)
    public void changeStatusBatch(List<String> items, int status) {
        // 1. 按 ID 升序加锁，逐条复核更新权限。
        List<CvSkill> rows = lockBatch(items, "update");

        // 2. 只写入发生变化的状态。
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
    public List<ManualOrderRow> manualOrder() {
        adminGuard.requireAll("cv:skill:query");
        adminGuard.requireAll("cv:skill:update");
        return manualOrderService.snapshot(ManualOrderScope.SKILL, null);
    }

    /**
     * 保存技能排序，拒绝覆盖已变更的顺序。
     *
     * @param orderedIds 按新顺序排列的完整 ID 列表
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.SORT_ORDER, target = "cv:skill", permission = "cv:skill:update")
    @CacheEvict(cacheNames = CacheConstant.SKILLS, allEntries = true)
    public void saveManualOrder(List<String> orderedIds) {
        // 1. 锁住操作者后复核更新权限。
        adminGuard.lockActorAndRequireAll("cv:skill:update");

        // 2. 排序服务锁住全部记录后再次检查权限，再保存顺序。
        manualOrderService.save(ManualOrderScope.SKILL, null, orderedIds,
                () -> adminGuard.requireAll("cv:skill:update"));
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
     * 按 ID 升序锁定并检查整批记录，全部通过后才允许写入。
     *
     * @param items 选中的记录 ID
     * @param operation 操作权限后缀
     * @return 按 ID 升序锁定的记录
     */
    private List<CvSkill> lockBatch(List<String> items, String operation) {
        List<CvSkill> rows = new ArrayList<>(items.size());
        for (long item : BatchUtils.ids(items)) {
            long id = item;
            CvSkill row = lockSkill(id, operation);
            rows.add(row);
        }
        return rows;
    }

    /**
     * 锁住操作者和目标记录，每次等待结束后重新检查原 Token、账号启用状态和本次操作权限。
     *
     * @param id 技能 ID
     * @param operation 操作权限后缀
     * @return 已锁定的技能记录
     */
    private CvSkill lockSkill(long id, String operation) {
        return adminGuard.lockResource("cv:skill:" + operation, true,
                () -> skillMapper.lockById(id), MessageConstant.PROFILE_NOT_FOUND);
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
