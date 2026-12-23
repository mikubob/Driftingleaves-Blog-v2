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
 * 技能服务实现类
 * 维护技能资料、状态和顺序，写入时同步图标引用，事务提交后清理公开列表缓存。
 */
@Service
@RequiredArgsConstructor
public class SkillServiceImpl implements ISkillService {

    /**
     * 手动排序通用服务
     */
    private final ManualOrderService manualOrderService;

    /**
     * 技能数据访问层
     */
    private final SkillMapper skillMapper;

    /**
     * 后台访问与数据范围守卫
     */
    private final AdminGuard adminGuard;

    /**
     * 文件引用解析与同步工具类
     */
    private final FileUrlUtils fileUrls;

    /**
     * 分页查询前台公开技能列表
     * 仅返回启用状态的技能并按页缓存，过滤后台管理字段。
     *
     * @param query 分页查询参数
     * @return 公开技能分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.SKILLS,
            key = "'page:' + #p0.page + ':' + #p0.pageSize",
            unless = "#result == null")
    public PageResult<SkillPublicVO> publicItems(PageQueryDTO query) {
        // 1. 分页查询启用的公开技能记录
        Page<CvSkill> page = new Page<>(query.getPage(), query.getPageSize());
        IPage<CvSkill> rows = skillMapper.resourcePage(page, null, true);

        // 2. 转换为前台公开展示视图并封装分页结果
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
     * 分页查询后台技能列表
     * 需具备全站技能查询权限，支持关键词与状态筛选。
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
     * 根据 ID 查询后台技能详情
     * 需具备全站技能查询权限，记录不存在时抛出 404 异常。
     *
     * @param id 技能 ID
     * @return 技能详情实体
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public CvSkill detail(long id) {
        adminGuard.requireAll("cv:skill:query");
        return requireItem(skillMapper.selectById(id));
    }

    /**
     * 新增技能记录
     * 校验图标地址和全站创建权限，在同一事务内保存记录、同步图标引用并清理公开缓存。
     *
     * @param request 技能创建参数
     * @return 保存并回查后的技能记录
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.CREATE, target = "cv:skill", permission = "cv:skill:create")
    @CacheEvict(cacheNames = CacheConstant.SKILLS, allEntries = true)
    public CvSkill create(SkillCreateDTO request) {
        // 1. 校验图标格式及后台创建权限
        validate(request);
        adminGuard.requireAll("cv:skill:create");

        // 2. 组装技能字段与初始状态并写入数据库
        CvSkill row = new CvSkill();
        assign(row, request);
        row.setStatus(request.getStatus());
        skillMapper.insert(row);

        // 3. 同步图标文件引用并回查保存后的完整记录
        fileUrls.images("SKILL", row.getSkillId(), row.getIcon());
        return skillMapper.selectById(row.getSkillId());
    }

    /**
     * 更新技能资料
     * 仅替换允许编辑的字段并保留当前启停状态，同步维护图标文件引用与缓存。
     *
     * @param id 目标技能 ID
     * @param request 技能写入参数
     * @return 更新并回查后的技能记录
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPDATE, target = "cv:skill", permission = "cv:skill:update", targetIdArgument = 0)
    @CacheEvict(cacheNames = CacheConstant.SKILLS, allEntries = true)
    public CvSkill update(long id, SkillWriteDTO request) {
        // 1. 校验图标格式并核验更新权限及目标记录存在性
        validate(request);
        CvSkill row = loadSkill(id, "update");

        // 2. 完整替换允许编辑的字段，保留原启停状态
        assign(row, request);
        skillMapper.replace(row);

        // 3. 同步图标文件引用并回查最新记录
        fileUrls.images("SKILL", row.getSkillId(), row.getIcon());
        return skillMapper.selectById(id);
    }

    /**
     * 批量删除技能
     * 先校验全站删除权限与整批目标存在性，任一目标不存在则整批回滚，删除同时清理图标文件引用。
     *
     * @param items 选中的技能 ID 字符串列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "cv:skill", permission = "cv:skill:delete")
    @CacheEvict(cacheNames = CacheConstant.SKILLS, allEntries = true)
    public void deleteBatch(List<String> items) {
        // 1. 校验全站删除权限并核实整批目标全部存在
        adminGuard.requireAll("cv:skill:delete");
        List<Long> ids = BatchUtils.ids(items);
        List<CvSkill> rows = skillMapper.selectByIds(ids);
        BatchUtils.requireCount(ids, rows.size(), MessageConstant.PROFILE_NOT_FOUND);

        // 2. 逐条删除技能记录并清理对应的文件引用
        for (CvSkill row : rows) {
            long id = row.getSkillId();
            skillMapper.deleteById(id);
            fileUrls.clear("SKILL", id);
        }
    }

    /**
     * 批量修改技能启停状态
     * 先检查全站更新权限与整批目标完整性，仅对状态发生变化的记录执行更新。
     *
     * @param items 选中的技能 ID 字符串列表
     * @param status 目标启停状态
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "cv:skill", permission = "cv:skill:update")
    @CacheEvict(cacheNames = CacheConstant.SKILLS, allEntries = true)
    public void changeStatusBatch(List<String> items, int status) {
        // 1. 校验全站更新权限并确认整批目标均存在
        adminGuard.requireAll("cv:skill:update");
        List<Long> ids = BatchUtils.ids(items);
        List<CvSkill> rows = skillMapper.selectByIds(ids);
        BatchUtils.requireCount(ids, rows.size(), MessageConstant.PROFILE_NOT_FOUND);

        // 2. 仅更新状态发生变化的技能记录
        for (CvSkill row : rows) {
            if (row.getStatus() != status) {
                skillMapper.updateStatus(row.getSkillId(), status);
                row.setStatus(status);
            }
        }
    }

    /**
     * 查询全部技能的手动排序快照
     * 需要同时具备技能查询与更新两项全站权限。
     *
     * @return 按当前排序排列的完整技能顺序列表
     */
    @Override
    public List<ManualOrderVO> manualOrder() {
        adminGuard.requireAll("cv:skill:query");
        adminGuard.requireAll("cv:skill:update");
        return manualOrderService.snapshot(ManualOrderScope.SKILL, null);
    }

    /**
     * 保存技能的手动排序结果
     * 提交的 ID 列表必须与当前全部技能完全一致，更新后清除公开技能缓存。
     *
     * @param orderedIds 按新顺序排列的完整技能 ID 列表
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
     * 校验技能图标格式
     * 仅做本地格式与协议校验，不发起外部网络探测。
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
     * 将写入参数中的可编辑字段赋值到技能实体
     * 允许将可空字段显式置为 null 以覆盖数据库旧值。
     *
     * @param row 目标技能实体
     * @param request 技能写入参数
     */
    private void assign(CvSkill row, SkillWriteDTO request) {
        row.setName(request.getName());
        row.setDescription(request.getDescription());
        row.setIcon(request.getIcon());
        row.setSortOrder(request.getSortOrder());
    }

    /**
     * 校验全站操作权限并加载目标技能记录
     * 权限校验通过后再确认记录存在性，避免未授权探测资源 ID。
     *
     * @param id 技能 ID
     * @param operation 操作权限后缀（如 update）
     * @return 已确认存在的技能记录
     */
    private CvSkill loadSkill(long id, String operation) {
        return adminGuard.requireResource("cv:skill:" + operation, true,
                () -> skillMapper.selectById(id), MessageConstant.PROFILE_NOT_FOUND);
    }

    /**
     * 校验技能记录是否存在
     * 调用前须先完成权限校验，不存在时抛出 404 业务异常。
     *
     * @param row 数据库查询得到的技能记录
     * @return 已确认存在的技能实体
     */
    private CvSkill requireItem(CvSkill row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND,
                    MessageConstant.PROFILE_NOT_FOUND);
        }
        return row;
    }
}
