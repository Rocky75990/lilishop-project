package cn.lili.modules.store.mapper;

import cn.lili.modules.store.entity.dos.Store;
import cn.lili.modules.store.entity.vos.StoreNumVO;
import cn.lili.modules.store.entity.vos.StoreVO;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Constants;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 店铺数据处理层
 *
 * @author pikachu
 * @since2020-03-07 09:18:56
 */
public interface StoreMapper extends BaseMapper<Store> {

    /**
     * 获取店铺详细
     *
     * @param id 店铺ID
     * @return 店铺VO
     */
    @Select("select s.*, " +
            "(select d.commission_mode from li_store_detail d where d.store_id = s.id limit 1) as commission_mode, " +
            "(select d.commission_rate from li_store_detail d where d.store_id = s.id limit 1) as commission_rate " +
            "from li_store s where s.id=#{id} ")
    StoreVO getStoreDetail(String id);

    /**
     * 获取店铺分页列表
     *
     * @param page         分页
     * @param queryWrapper 查询条件
     * @return 店铺VO分页列表
     */
    @Select("select s.*, " +
            "(select d.commission_mode from li_store_detail d where d.store_id = s.id limit 1) as commission_mode, " +
            "(select d.commission_rate from li_store_detail d where d.store_id = s.id limit 1) as commission_rate, " +
            "(select count(*) from li_order o where o.store_id = s.id and o.delete_flag = 0) as order_num " +
            "from li_store as s ${ew.customSqlSegment}")
    IPage<StoreVO> getStoreList(IPage<StoreVO> page, @Param(Constants.WRAPPER) Wrapper<StoreVO> queryWrapper);

    /**
     * 按店铺状态统计各状态数量（不包含逻辑删除店铺）
     *
     * @param queryWrapper 非状态筛选查询条件
     * @return 各状态店铺数量统计
     */
    @Select("select " +
            "COUNT(CASE WHEN s.store_disable IN ('OPEN', 'CLOSED') THEN 1 END) as all_num, " +
            "COUNT(CASE WHEN s.store_disable = 'OPEN' THEN 1 END) as open_num, " +
            "COUNT(CASE WHEN s.store_disable = 'CLOSED' THEN 1 END) as closed_num, " +
            "COUNT(CASE WHEN s.store_disable = 'APPLYING' THEN 1 END) as applying_num, " +
            "COUNT(CASE WHEN s.store_disable = 'REFUSED' THEN 1 END) as refused_num " +
            "from li_store as s ${ew.customSqlSegment}")
    StoreNumVO getStoreNumVO(@Param(Constants.WRAPPER) Wrapper<Store> queryWrapper);


    /**
     * 修改店铺收藏数据
     *
     * @param storeId 店铺id
     * @param num     收藏数量
     */
    @Update("update li_store set collection_num = collection_num + #{num} where id = #{storeId}")
    void updateCollection(String storeId, Integer num);

}
