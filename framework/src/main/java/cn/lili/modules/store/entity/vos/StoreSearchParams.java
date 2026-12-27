package cn.lili.modules.store.entity.vos;

import cn.hutool.core.date.DateUtil;
import cn.lili.common.utils.StringUtils;
import cn.lili.common.vo.PageVO;
import cn.lili.modules.store.entity.enums.StoreStatusEnum;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serializable;

/**
 * 店铺搜索参数VO
 *
 * @author pikachu
 * @since 2020-03-07 17:02:05
 */
@Data
@EqualsAndHashCode(callSuper = false)
public class StoreSearchParams extends PageVO implements Serializable {

    private static final long serialVersionUID = 6916054310764833369L;

    @Schema(description = "客户名称")
    private String memberName;

    @Schema(description = "店铺名称")
    private String storeName;
    /**
     * @see StoreStatusEnum
     */
    @Schema(description = "店铺状态")
    private String storeDisable;

    @Schema(description = "开始时间")
    private String startDate;

    @Schema(description = "结束时间")
    private String endDate;

    @Schema(description = "是否自营，为空不限")
    private Boolean selfOperated;

    /**
     * 构造店铺分页列表查询条件，包含逻辑删除过滤、基础筛选条件及店铺状态条件。
     *
     * @param <T> 查询返回类型
     * @return MyBatis-Plus 查询条件包装器
     */
    public <T> QueryWrapper<T> queryWrapper() {
        QueryWrapper<T> queryWrapper = baseQueryWrapper();
        if (StringUtils.isNotEmpty(storeDisable)) {
            queryWrapper.eq("s.store_disable", storeDisable);
        } else {
            queryWrapper.and(Wrapper -> Wrapper.eq("s.store_disable", StoreStatusEnum.OPEN.name()).or().eq("s.store_disable", StoreStatusEnum.CLOSED.name()));
        }
        return queryWrapper;
    }

    /**
     * 构造店铺状态数量统计查询条件，仅保留逻辑删除过滤与非状态筛选条件，忽略当前选中的店铺状态。
     *
     * @param <T> 查询返回类型
     * @return MyBatis-Plus 查询条件包装器
     */
    public <T> QueryWrapper<T> statusCountQueryWrapper() {
        return baseQueryWrapper();
    }

    /**
     * 构造店铺列表与状态统计共用的基础查询条件（逻辑删除、名称、时间范围与自营标识）。
     *
     * @param <T> 查询返回类型
     * @return MyBatis-Plus 查询条件包装器
     */
    private <T> QueryWrapper<T> baseQueryWrapper() {
        QueryWrapper<T> queryWrapper = new QueryWrapper<>();
        // StoreMapper.getStoreList / getStoreNumVO 使用自定义 SQL，需显式过滤逻辑删除的店铺
        queryWrapper.eq("s.delete_flag", false);
        if (StringUtils.isNotEmpty(storeName)) {
            queryWrapper.like("s.store_name", storeName);
        }
        if (StringUtils.isNotEmpty(memberName)) {
            queryWrapper.like("s.member_name", memberName);
        }
        //按时间查询
        if (StringUtils.isNotEmpty(startDate)) {
            queryWrapper.ge("s.create_time", DateUtil.parse(startDate));
        }
        if (StringUtils.isNotEmpty(endDate)) {
            queryWrapper.le("s.create_time", DateUtil.parse(endDate));
        }
        if (selfOperated != null) {
            queryWrapper.eq("s.self_operated", selfOperated);
        }
        return queryWrapper;
    }
}
