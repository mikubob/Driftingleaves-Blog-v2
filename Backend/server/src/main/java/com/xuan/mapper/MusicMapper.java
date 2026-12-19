package com.xuan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.xuan.dto.DisplayQueryDTO;
import com.xuan.entity.BlogFile;
import com.xuan.entity.BlogMusic;
import com.xuan.vo.MusicPublicVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;


/**
 * 音乐数据访问接口。
 */
@Mapper
public interface MusicMapper extends BaseMapper<BlogMusic> {

    /**
     * 分页查询公开音乐，只返回展示曲目的生效字段。
     *
     * @param page 分页参数
     * @return 公开曲目分页结果
     */
    IPage<MusicPublicVO> publicPage(IPage<MusicPublicVO> page);

    /**
     * 分页查询后台音乐。
     *
     * @param page 分页参数
     * @param query 查询条件
     * @return 音乐分页结果
     */
    IPage<BlogMusic> resourcePage(IPage<BlogMusic> page,
            @Param("query") DisplayQueryDTO query);

    /**
     * 加行锁查询音乐记录，调用方须处于写事务内。
     *
     * @param id 音乐 ID
     * @return 锁定的音乐记录，不存在时返回 null
     */
    BlogMusic lockById(@Param("id") long id);

    /**
     * 完整更新音乐资料，显式写入可空字段以支持清空。
     *
     * @param row 待更新的音乐实体
     * @return 受影响行数
     */
    int replace(@Param("row") BlogMusic row);

    /**
     * 读取公开曲目引用的文件。
     *
     * @param id 文件 ID
     * @return 文件资料，无公开引用时返回 null
     */
    BlogFile publicFile(@Param("id") long id);

    /**
     * 更新音乐展示状态
     *
     * @param id 音乐 ID
     * @param status 目标状态
     * @return 受影响行数
     */
    int updateStatus(@Param("id") long id, @Param("status") int status);
}
