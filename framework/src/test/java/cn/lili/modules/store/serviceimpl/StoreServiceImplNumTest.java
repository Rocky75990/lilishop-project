package cn.lili.modules.store.serviceimpl;

import cn.lili.cache.Cache;
import cn.lili.common.properties.MessageTopicProperties;
import cn.lili.message.LiliMessageTemplate;
import cn.lili.modules.goods.support.GoodsSkuReadSupport;
import cn.lili.modules.goods.support.GoodsStoreMarketSupport;
import cn.lili.modules.member.mapper.FootprintMapper;
import cn.lili.modules.member.service.ClerkService;
import cn.lili.modules.member.support.MemberAccountSupport;
import cn.lili.modules.store.entity.dos.Store;
import cn.lili.modules.store.entity.enums.StoreStatusEnum;
import cn.lili.modules.store.entity.vos.StoreNumVO;
import cn.lili.modules.store.entity.vos.StoreSearchParams;
import cn.lili.modules.store.mapper.StoreMapper;
import cn.lili.modules.store.service.StoreDetailService;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 店铺状态数量统计服务单元测试。
 *
 * @author Bulbasaur
 * @since 2026-12-22
 */
class StoreServiceImplNumTest {

    private StoreServiceImpl storeService;
    private StoreMapper storeMapper;

    /**
     * 初始化被测店铺服务及其模拟依赖。
     */
    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        storeMapper = mock(StoreMapper.class);
        storeService = new StoreServiceImpl(
                storeMapper,
                mock(MemberAccountSupport.class),
                mock(ClerkService.class),
                mock(GoodsStoreMarketSupport.class),
                mock(GoodsSkuReadSupport.class),
                mock(StoreDetailService.class),
                mock(MessageTopicProperties.class),
                mock(LiliMessageTemplate.class),
                mock(FootprintMapper.class),
                mock(Cache.class)
        );
    }

    /**
     * 验证统计店铺状态数量时透传非状态筛选条件、忽略 storeDisable，并将空字段归一为 0。
     */
    @Test
    @SuppressWarnings("unchecked")
    void getStoreNumVOIgnoresStoreDisableAndNormalizesNullFields() {
        StoreNumVO mapperResult = new StoreNumVO();
        mapperResult.setAllNum(12);
        mapperResult.setOpenNum(9);
        mapperResult.setClosedNum(3);
        mapperResult.setApplyingNum(null);
        mapperResult.setRefusedNum(2);
        when(storeMapper.getStoreNumVO(any(Wrapper.class))).thenReturn(mapperResult);

        StoreSearchParams params = new StoreSearchParams();
        params.setStoreName("优选");
        params.setStoreDisable(StoreStatusEnum.OPEN.name());

        StoreNumVO result = storeService.getStoreNumVO(params);

        ArgumentCaptor<Wrapper<Store>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(storeMapper).getStoreNumVO(captor.capture());
        String sqlSegment = captor.getValue().getSqlSegment();
        assertThat(sqlSegment).contains("s.delete_flag").contains("s.store_name").doesNotContain("s.store_disable");
        assertThat(result.getAllNum()).isEqualTo(12);
        assertThat(result.getOpenNum()).isEqualTo(9);
        assertThat(result.getClosedNum()).isEqualTo(3);
        assertThat(result.getApplyingNum()).isZero();
        assertThat(result.getRefusedNum()).isEqualTo(2);
    }

    /**
     * 验证入参为 null 或底层统计返回 null 时兜底返回全 0 统计对象。
     */
    @Test
    @SuppressWarnings("unchecked")
    void getStoreNumVOFallsBackToZeroWhenNull() {
        when(storeMapper.getStoreNumVO(any(Wrapper.class))).thenReturn(null);

        StoreNumVO result = storeService.getStoreNumVO(null);

        assertThat(result.getAllNum()).isZero();
        assertThat(result.getOpenNum()).isZero();
        assertThat(result.getClosedNum()).isZero();
        assertThat(result.getApplyingNum()).isZero();
        assertThat(result.getRefusedNum()).isZero();
    }
}
