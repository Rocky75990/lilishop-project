package cn.lili.modules.store.entity.vos;

import cn.lili.modules.store.entity.enums.StoreStatusEnum;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 店铺搜索参数查询条件构造单元测试。
 *
 * @author Bulbasaur
 * @since 2026-12-08
 */
class StoreSearchParamsTest {

    /** 验证自定义店铺列表查询始终过滤逻辑删除记录，避免已删测试店铺透出。 */
    @Test
    void queryWrapperAlwaysFiltersSoftDeletedStores() {
        StoreSearchParams params = new StoreSearchParams();
        params.setStoreDisable(StoreStatusEnum.OPEN.name());

        QueryWrapper<StoreVO> wrapper = params.queryWrapper();
        String sqlSegment = wrapper.getSqlSegment();

        assertTrue(sqlSegment.contains("s.delete_flag"), "查询条件必须包含逻辑删除过滤");
        assertTrue(sqlSegment.contains("s.store_disable"), "查询条件必须包含店铺状态过滤");
        assertEquals(Boolean.FALSE, wrapper.getParamNameValuePairs().get("MPGENVAL1"));
        assertEquals(StoreStatusEnum.OPEN.name(), wrapper.getParamNameValuePairs().get("MPGENVAL2"));
    }

    /** 验证未指定状态时默认仅筛选营业中与已关闭店铺，仍保留逻辑删除过滤。 */
    @Test
    void queryWrapperDefaultsToOpenOrClosedAndNotDeleted() {
        StoreSearchParams params = new StoreSearchParams();

        QueryWrapper<StoreVO> wrapper = params.queryWrapper();
        String sqlSegment = wrapper.getSqlSegment();

        assertTrue(sqlSegment.contains("s.delete_flag"));
        assertTrue(sqlSegment.contains("s.store_disable"));
        assertEquals(Boolean.FALSE, wrapper.getParamNameValuePairs().get("MPGENVAL1"));
    }

    /** 验证状态数量统计条件保留逻辑删除与非状态筛选，但忽略 storeDisable 避免把其他页签数量筛成 0。 */
    @Test
    void statusCountQueryWrapperKeepsFiltersAndIgnoresStoreDisable() {
        StoreSearchParams params = new StoreSearchParams();
        params.setStoreDisable(StoreStatusEnum.OPEN.name());
        params.setStoreName("旗舰店");
        params.setMemberName("alice");
        params.setSelfOperated(Boolean.TRUE);
        params.setStartDate("2026-01-01 00:00:00");
        params.setEndDate("2026-12-31 23:59:59");

        QueryWrapper<StoreVO> wrapper = params.statusCountQueryWrapper();
        String sqlSegment = wrapper.getSqlSegment();

        assertTrue(sqlSegment.contains("s.delete_flag"), "统计条件必须包含逻辑删除过滤");
        assertTrue(sqlSegment.contains("s.store_name"), "统计条件应保留店铺名称筛选");
        assertTrue(sqlSegment.contains("s.member_name"), "统计条件应保留会员名称筛选");
        assertTrue(sqlSegment.contains("s.create_time"), "统计条件应保留创建时间筛选");
        assertTrue(sqlSegment.contains("s.self_operated"), "统计条件应保留自营标识筛选");
        assertFalse(sqlSegment.contains("s.store_disable"), "统计条件不应受当前选中状态过滤限制");
        assertEquals(Boolean.FALSE, wrapper.getParamNameValuePairs().get("MPGENVAL1"));
    }
}
