package com.xuan.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.xuan.dto.BatchItemDTO;
import com.xuan.dto.CategoryCreateDTO;
import com.xuan.dto.CategoryQueryDTO;
import com.xuan.dto.CategoryUpdateDTO;
import com.xuan.dto.PageQueryDTO;
import com.xuan.entity.BlogCategory;
import com.xuan.model.ManualOrderRow;
import com.xuan.model.ResourceVersion;
import com.xuan.result.PageResult;
import com.xuan.vo.BatchVersionsVO;
import com.xuan.vo.CategoryProfileVO;
import com.xuan.vo.CategoryPublicDetailVO;

import java.util.List;

/**
 * 分类业务接口，分类全站共用，SELF 也能操作全部分类，不按作者筛选。
 */
public interface ICategoryService extends IService<BlogCategory> {

    /**
     * 查询同一范围内的完整顺序和版本。
     *
     * @return 完整顺序和排序版本
     */
    ResourceVersion<List<ManualOrderRow>> manualOrder();

    /**
     * 保存手动排序。
     *
     * @param orderedIds 按新顺序排列的完整 ID 列表
     * @param revision 客户端提交的排序版本
     */
    void saveManualOrder(List<String> orderedIds, String revision);

    /**
     * 获取展示中的分类，只返回前台需要的资料。
     *
     * @param query 分页及筛选条件
     * @return 公开分类分页结果
     */
    PageResult<CategoryPublicDetailVO> publicCategories(PageQueryDTO query);

    /**
     * 按大小写敏感 slug 查询展示中的分类，计数只含公开文章。
     *
     * @param slug 分类路径标识
     * @return 公开分类详情
     */
    CategoryPublicDetailVO publicDetail(String slug);

    /**
     * 获取后台分类列表，隐藏分类也能查。
     *
     * @param query 分页及筛选条件
     * @return 后台分类分页结果
     */
    PageResult<BlogCategory> listCategories(CategoryQueryDTO query);

    /**
     * 获取分类详情和当前版本，不存在就返回 404。
     *
     * @param id 分类 ID
     * @return 分类详情及当前版本
     */
    CategoryProfileVO detail(long id);

    /**
     * 创建分类，不自动修改文章。
     *
     * @param request 分类写入参数
     * @return 创建后的分类
     */
    BlogCategory create(CategoryCreateDTO request);

    /**
     * 根据 ID 更新分类，先锁住分类并检查版本，再完整替换资料，保留展示状态。
     *
     * @param id 分类 ID
     * @param request 分类写入参数
     * @param revision 客户端提交的版本
     * @return 更新后的分类及版本
     */
    CategoryProfileVO update(long id, CategoryUpdateDTO request, String revision);

    /**
     * 批量展示或隐藏分类，全部目标检查通过后写入，版本按原选择顺序返回。
     *
     * @param items 按请求顺序提交的目标 ID 和版本
     * @param status 目标状态
     * @return 按请求顺序返回的最新版本
     */
    BatchVersionsVO changeStatusBatch(List<BatchItemDTO> items, int status);

    /**
     * 整批核对版本后清空文章的分类引用并删除分类，保留文章。
     *
     * @param items 按请求顺序提交的目标 ID 和版本
     */
    void deleteBatch(List<BatchItemDTO> items);
}
