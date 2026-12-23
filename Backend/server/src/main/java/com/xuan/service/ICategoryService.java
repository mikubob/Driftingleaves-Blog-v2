package com.xuan.service;

import com.xuan.dto.CategoryCreateDTO;
import com.xuan.dto.CategoryUpdateDTO;
import com.xuan.dto.KeywordStatusQueryDTO;
import com.xuan.dto.PageQueryDTO;
import com.xuan.entity.BlogCategory;
import com.xuan.result.PageResult;
import com.xuan.vo.CategoryPublicDetailVO;
import com.xuan.vo.ManualOrderVO;

import java.util.List;

/**
 * 分类服务接口 - 定义文章分类展示、排序及后台管理相关的业务操作方法
 * 涵盖公开分类查询、手动排序维护、增删改及批量状态变更，分类全站共用且不按作者缩小数据范围
 */
public interface ICategoryService {

    /**
     * 查询分类手动排序列表
     * 返回当前全部分类按既有顺序排列的完整排序项，供后台拖拽排序使用
     *
     * @return 全部分类的手动排序视图列表
     */
    List<ManualOrderVO> manualOrder();

    /**
     * 保存全部分类的手动排序结果
     * 校验传入 ID 集合与全部分类严格一致后在同一事务中批量更新排序号
     *
     * @param orderedIds 按新顺序排列的完整分类 ID 列表
     */
    void saveManualOrder(List<String> orderedIds);

    /**
     * 分页查询前台展示中的公开分类列表
     * 仅返回启用展示的分类及公开字段，过滤隐藏分类与后台状态信息
     *
     * @param query 分页查询条件
     * @return 公开分类详情分页结果
     */
    PageResult<CategoryPublicDetailVO> publicCategories(PageQueryDTO query);

    /**
     * 根据路径标识查询公开分类详情
     * 按大小写敏感的 slug 匹配展示中的分类，返回的文章计数仅包含公开文章
     *
     * @param slug 分类唯一路径标识
     * @return 公开分类详情视图
     */
    CategoryPublicDetailVO publicDetail(String slug);

    /**
     * 分页查询后台分类列表
     * 支持按关键词与状态筛选，包含隐藏状态的分类记录
     *
     * @param query 关键词、状态及分页查询条件
     * @return 后台分类分页结果
     */
    PageResult<BlogCategory> listCategories(KeywordStatusQueryDTO query);

    /**
     * 根据分类 ID 查询后台分类详情
     * 在只读事务中读取完整分类资料，目标分类不存在时返回 404
     *
     * @param id 目标分类 ID
     * @return 分类实体详情
     */
    BlogCategory detail(long id);

    /**
     * 创建新的文章分类
     * 校验唯一性后落库分类资料，不自动修改已有文章的分类归属
     *
     * @param request 分类创建参数
     * @return 创建成功后的分类实体
     */
    BlogCategory create(CategoryCreateDTO request);

    /**
     * 根据分类 ID 更新分类资料
     * 完整替换允许编辑的分类字段，同时保留原有展示状态不被覆盖
     *
     * @param id 目标分类 ID
     * @param request 分类更新参数
     * @return 更新后的分类实体
     */
    BlogCategory update(long id, CategoryUpdateDTO request);

    /**
     * 批量修改分类的展示或隐藏状态
     * 校验全部目标分类存在及权限后统一写入，任一失败则整批回滚
     *
     * @param items 待修改状态的分类 ID 字符串列表
     * @param status 目标展示状态值
     */
    void changeStatusBatch(List<String> items, int status);

    /**
     * 批量删除分类并解除文章关联
     * 在同一事务中清空受影响文章的分类引用后删除分类记录，保留文章本体
     *
     * @param items 待删除的分类 ID 字符串列表
     */
    void deleteBatch(List<String> items);
}
