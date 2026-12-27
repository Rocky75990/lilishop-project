package cn.lili.modules.goods.serviceimpl;

import cn.lili.cache.Cache;
import cn.lili.cache.CachePrefix;
import cn.lili.common.properties.MessageTopicProperties;
import cn.lili.common.security.AuthUser;
import cn.lili.common.security.context.UserContext;
import cn.lili.common.security.enums.UserEnums;
import cn.lili.modules.goods.entity.dos.Goods;
import cn.lili.modules.goods.entity.dos.GoodsGallery;
import cn.lili.modules.goods.entity.dto.GoodsOperationDTO;
import cn.lili.modules.goods.entity.enums.GoodsAuthEnum;
import cn.lili.modules.goods.entity.enums.GoodsStatusEnum;
import cn.lili.modules.goods.entity.enums.GoodsTypeEnum;
import cn.lili.modules.goods.entity.vos.GoodsVO;
import cn.lili.modules.goods.mapper.GoodsMapper;
import cn.lili.modules.goods.service.GoodsGalleryService;
import cn.lili.modules.goods.service.GoodsSearchParamService;
import cn.lili.modules.goods.service.GoodsSkuService;
import cn.lili.modules.goods.support.GoodsMarketAuditManager;
import cn.lili.modules.goods.support.GoodsSkuReadSupport;
import cn.lili.modules.goods.support.GoodsSkuStatusSupport;
import cn.lili.modules.goods.support.GoodsStockAggregateSupport;
import cn.lili.modules.goods.support.GoodsStoreMarketSupport;
import cn.lili.modules.goods.support.GoodsVOAssembler;
import cn.lili.modules.store.entity.vos.StoreVO;
import cn.lili.modules.store.service.StoreService;
import cn.lili.modules.system.entity.dos.Setting;
import cn.lili.modules.system.entity.dto.GoodsSetting;
import cn.lili.modules.system.entity.enums.SettingEnum;
import cn.lili.modules.system.service.SettingService;
import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 商品定时上下架无登录上下文执行、到期兜底补偿及新增/编辑商品 SPU 库存汇总回归测试。
 *
 * @author Bulbasaur
 * @since 2026-12-21
 */
class GoodsScheduledMarketAndInitialStockTest {

    private static final String STORE_ID = "store-20261221";
    private static final String GOODS_ID = "goods-20261221";

    private GoodsMapper goodsMapper;
    private GoodsSkuService goodsSkuService;
    private GoodsGalleryService goodsGalleryService;
    private GoodsSearchParamService goodsSearchParamService;
    private SettingService settingService;
    private StoreService storeService;
    private GoodsStockAggregateSupport stockAggregates;
    private Cache<GoodsVO> cache;
    private ApplicationEventPublisher eventPublisher;
    private GoodsServiceImpl goodsService;

    /**
     * 初始化商品实体的 MyBatis-Plus 元数据，支持 LambdaWrapper 解析字段。
     */
    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, Goods.class);
    }

    /**
     * 初始化商品服务及依赖桩对象。
     */
    @BeforeEach
    void setUp() {
        goodsMapper = mock(GoodsMapper.class);
        goodsSkuService = mock(GoodsSkuService.class);
        goodsGalleryService = mock(GoodsGalleryService.class);
        goodsSearchParamService = mock(GoodsSearchParamService.class);
        settingService = mock(SettingService.class);
        storeService = mock(StoreService.class);
        stockAggregates = mock(GoodsStockAggregateSupport.class);
        cache = mock(Cache.class);
        eventPublisher = mock(ApplicationEventPublisher.class);

        when(goodsMapper.update(org.mockito.ArgumentMatchers.<Goods>isNull(), any(Wrapper.class))).thenReturn(1);
        when(goodsMapper.updateById(any(Goods.class))).thenReturn(1);
        doAnswer(invocation -> {
            Goods goods = invocation.getArgument(0);
            if (goods.getId() == null) {
                goods.setId(GOODS_ID);
            }
            return 1;
        }).when(goodsMapper).insert(any(Goods.class));

        GoodsSetting goodsSetting = new GoodsSetting();
        goodsSetting.setGoodsCheck(true);
        Setting setting = new Setting();
        setting.setSettingValue(JSON.toJSONString(goodsSetting));
        when(settingService.get(SettingEnum.GOODS_SETTING.name())).thenReturn(setting);

        StoreVO storeVO = new StoreVO();
        storeVO.setId(STORE_ID);
        storeVO.setStoreName("测试优选旗舰店20261221");
        storeVO.setSelfOperated(false);
        when(storeService.getStoreDetail()).thenReturn(storeVO);

        GoodsGallery gallery = new GoodsGallery();
        gallery.setOriginal("https://img.example/o.png");
        gallery.setSmall("https://img.example/s.png");
        gallery.setThumbnail("https://img.example/t.png");
        when(goodsGalleryService.getGoodsGallery(anyString())).thenReturn(gallery);
        doNothing().when(goodsSkuService).add(any(Goods.class), any(GoodsOperationDTO.class));
        doNothing().when(goodsSkuService).update(any(Goods.class), any(GoodsOperationDTO.class));
        doNothing().when(goodsGalleryService).add(anyList(), anyString());

        MessageTopicProperties topicProperties = new MessageTopicProperties();
        topicProperties.setGoodsTopic("goods-topic");
        topicProperties.setPromotionTopic("promotion-topic");

        GoodsStoreMarketSupport storeMarkets = new GoodsStoreMarketSupport(goodsMapper, mock(GoodsSkuStatusSupport.class));
        GoodsVOAssembler voAssembler = new GoodsVOAssembler(goodsMapper, goodsGalleryService, mock(GoodsSkuReadSupport.class), null, null, (Cache) cache);
        GoodsMarketAuditManager auditManager = new GoodsMarketAuditManager(
                goodsMapper, storeMarkets, goodsSkuService, (Cache) cache, null, topicProperties, null, eventPublisher);

        goodsService = new GoodsServiceImpl(
                goodsMapper, settingService, goodsGalleryService, goodsSkuService, storeService, null,
                null, null, null, cache, goodsSearchParamService, voAssembler,
                stockAggregates, null, storeMarkets, auditManager);
    }

    @Test
    @DisplayName("定时上架执行在无 HTTP 登录上下文时仍成功上架并清理计划时间")
    void executeScheduledGoodsMarketUpperSucceedsWithoutHttpUserContext() {
        Goods eligible = new Goods();
        eligible.setId(GOODS_ID);
        eligible.setAuthFlag(GoodsAuthEnum.PASS.name());
        eligible.setDeleteFlag(false);
        when(goodsMapper.selectList(any(Wrapper.class))).thenReturn(List.of(eligible));

        try (MockedStatic<UserContext> userContext = mockStatic(UserContext.class, org.mockito.Mockito.CALLS_REAL_METHODS)) {
            userContext.when(UserContext::getCurrentUser).thenReturn(null);

            Boolean updated = goodsService.executeScheduledGoodsMarket(
                    List.of(GOODS_ID), GoodsStatusEnum.UPPER, "下午时段保洁服务定时上架");

            assertThat(updated).isTrue();
            verify(goodsSkuService).updateGoodsSkuStatusByGoodsIds(List.of(GOODS_ID), GoodsStatusEnum.UPPER.name());
            verify(cache).multiDel(List.of(CachePrefix.GOODS.getPrefix() + GOODS_ID));
        }
    }

    @Test
    @DisplayName("定时上架无符合条件商品（未审核通过或已删除）时跳过更新且不联动 SKU")
    void executeScheduledGoodsMarketUpperSkipsIneligibleGoods() {
        when(goodsMapper.selectList(any(Wrapper.class))).thenReturn(List.of());

        try (MockedStatic<UserContext> userContext = mockStatic(UserContext.class, org.mockito.Mockito.CALLS_REAL_METHODS)) {
            userContext.when(UserContext::getCurrentUser).thenReturn(null);

            Boolean updated = goodsService.executeScheduledGoodsMarket(
                    List.of(GOODS_ID), GoodsStatusEnum.UPPER, "定时上架");

            assertThat(updated).isFalse();
            verify(goodsMapper, never()).update(org.mockito.ArgumentMatchers.<Goods>isNull(), any(Wrapper.class));
            verify(goodsSkuService, never()).updateGoodsSkuStatusByGoodsIds(anyList(), anyString());
        }
    }

    @Test
    @DisplayName("到期兜底补偿任务同时扫描并执行到期上架与到期下架计划")
    void compensateOverdueScheduledGoodsMarketExecutesUpperAndDown() {
        Goods upperGoods = new Goods();
        upperGoods.setId("goods-upper-1");
        upperGoods.setAuthFlag(GoodsAuthEnum.PASS.name());
        upperGoods.setDeleteFlag(false);
        upperGoods.setScheduledUpperTime(new Date(System.currentTimeMillis() - 60_000L));
        upperGoods.setScheduledUpperReason("下午定时上架");

        Goods downGoods = new Goods();
        downGoods.setId("goods-down-1");
        downGoods.setAuthFlag(GoodsAuthEnum.PASS.name());
        downGoods.setDeleteFlag(false);
        downGoods.setScheduledDownTime(new Date(System.currentTimeMillis() - 60_000L));
        downGoods.setScheduledDownReason("");

        when(goodsMapper.selectList(any(Wrapper.class)))
                .thenReturn(List.of(upperGoods))
                .thenReturn(List.of(upperGoods))
                .thenReturn(List.of(downGoods))
                .thenReturn(List.of(downGoods));

        try (MockedStatic<UserContext> userContext = mockStatic(UserContext.class, org.mockito.Mockito.CALLS_REAL_METHODS)) {
            userContext.when(UserContext::getCurrentUser).thenReturn(null);

            int compensated = goodsService.compensateOverdueScheduledGoodsMarket();

            assertThat(compensated).isEqualTo(2);
            verify(goodsSkuService).updateGoodsSkuStatusByGoodsIds(List.of("goods-upper-1"), GoodsStatusEnum.UPPER.name());
            verify(goodsSkuService).updateGoodsSkuStatusByGoodsIds(List.of("goods-down-1"), GoodsStatusEnum.DOWN.name());
        }
    }

    @Test
    @DisplayName("新增实物多规格商品时将全部 SKU 库存汇总写入 SPU quantity")
    void addGoodsWritesAggregatedSkuStockToSpuQuantity() {
        GoodsOperationDTO dto = buildGoodsDto(
                GoodsTypeEnum.PHYSICAL_GOODS.name(),
                "template-1",
                List.of(skuMap("249", "120", "0.45", 40), skuMap("299", "150", "0.48", 35),
                        skuMap("249", "120", "0.45", 40), skuMap("299", "150", "0.48", 35))
        );

        try (MockedStatic<UserContext> userContext = mockStatic(UserContext.class)) {
            userContext.when(UserContext::getCurrentUser).thenReturn(storeUser());
            goodsService.addGoods(dto);
        }

        ArgumentCaptor<Goods> captor = ArgumentCaptor.forClass(Goods.class);
        verify(goodsMapper).insert(captor.capture());
        assertThat(captor.getValue().getQuantity()).isEqualTo(150);
        assertThat(captor.getValue().getMarketEnable()).isEqualTo(GoodsStatusEnum.UPPER.name());
    }

    @Test
    @DisplayName("新增电子卡券商品时 SPU 初始库存保持为 0 且默认下架")
    void addECouponGoodsKeepsZeroInitialQuantityAndDownStatus() {
        GoodsOperationDTO dto = buildGoodsDto(
                GoodsTypeEnum.E_COUPON.name(),
                "0",
                List.of(skuMap("50", "30", null, 10))
        );

        try (MockedStatic<UserContext> userContext = mockStatic(UserContext.class)) {
            userContext.when(UserContext::getCurrentUser).thenReturn(storeUser());
            goodsService.addGoods(dto);
        }

        ArgumentCaptor<Goods> captor = ArgumentCaptor.forClass(Goods.class);
        verify(goodsMapper).insert(captor.capture());
        assertThat(captor.getValue().getQuantity()).isZero();
        assertThat(captor.getValue().getMarketEnable()).isEqualTo(GoodsStatusEnum.DOWN.name());
    }

    @Test
    @DisplayName("编辑实物商品同步更新 SPU 汇总库存；编辑已有卡密库存的电子卡券不覆盖为 0")
    void editGoodsSyncsPhysicalStockAndPreservesECouponPoolStock() {
        Goods existingPhysical = new Goods();
        existingPhysical.setId(GOODS_ID);
        existingPhysical.setStoreId(STORE_ID);
        existingPhysical.setGoodsType(GoodsTypeEnum.PHYSICAL_GOODS.name());
        when(goodsMapper.selectById(GOODS_ID)).thenReturn(existingPhysical);

        GoodsOperationDTO physicalDto = buildGoodsDto(
                GoodsTypeEnum.PHYSICAL_GOODS.name(),
                "template-1",
                List.of(skuMap("169", "80", "1.2", 65))
        );

        try (MockedStatic<UserContext> userContext = mockStatic(UserContext.class)) {
            userContext.when(UserContext::getCurrentUser).thenReturn(storeUser());
            goodsService.editGoods(physicalDto, GOODS_ID);
        }

        ArgumentCaptor<Goods> physicalCaptor = ArgumentCaptor.forClass(Goods.class);
        verify(goodsMapper).updateById(physicalCaptor.capture());
        assertThat(physicalCaptor.getValue().getQuantity()).isEqualTo(65);
        assertThat(physicalCaptor.getValue().getMarketEnable()).isEqualTo(GoodsStatusEnum.UPPER.name());

        String eCouponId = "goods-ecoupon-2";
        Goods existingECoupon = new Goods();
        existingECoupon.setId(eCouponId);
        existingECoupon.setStoreId(STORE_ID);
        existingECoupon.setGoodsType(GoodsTypeEnum.E_COUPON.name());
        when(goodsMapper.selectById(eCouponId)).thenReturn(existingECoupon);
        when(stockAggregates.getGoodsStock(eCouponId)).thenReturn(3);

        GoodsOperationDTO eCouponDto = buildGoodsDto(
                GoodsTypeEnum.E_COUPON.name(),
                "0",
                List.of(skuMap("50", "30", null, 0))
        );

        try (MockedStatic<UserContext> userContext = mockStatic(UserContext.class)) {
            userContext.when(UserContext::getCurrentUser).thenReturn(storeUser());
            goodsService.editGoods(eCouponDto, eCouponId);
        }

        ArgumentCaptor<Goods> allUpdates = ArgumentCaptor.forClass(Goods.class);
        verify(goodsMapper, org.mockito.Mockito.times(2)).updateById(allUpdates.capture());
        Goods eCouponSaved = allUpdates.getAllValues().get(1);
        assertThat(eCouponSaved.getQuantity()).isNull();
        assertThat(eCouponSaved.getMarketEnable()).isEqualTo(GoodsStatusEnum.UPPER.name());
        verify(stockAggregates).updateStock(eq(eCouponId));
    }

    /**
     * 构造商家测试用户上下文对象。
     *
     * @return 商家角色认证用户
     */
    private AuthUser storeUser() {
        return AuthUser.builder()
                .id("seller-1")
                .storeId(STORE_ID)
                .role(UserEnums.STORE)
                .username("13826122104")
                .build();
    }

    /**
     * 构造商品发布/编辑入参。
     *
     * @param goodsType  商品类型编码
     * @param templateId 运费模板 ID
     * @param skuList    SKU 参数列表
     * @return 完整合法的 GoodsOperationDTO
     */
    private GoodsOperationDTO buildGoodsDto(String goodsType, String templateId, List<Map<String, Object>> skuList) {
        GoodsOperationDTO dto = new GoodsOperationDTO();
        dto.setGoodsName("测试真实商品");
        dto.setGoodsType(goodsType);
        dto.setCategoryPath("1,2,3");
        dto.setGoodsUnit("件");
        dto.setTemplateId(templateId);
        dto.setPrice(new BigDecimal("169"));
        dto.setRelease(true);
        dto.setRecommend(false);
        dto.setGoodsGalleryList(List.of("https://img.example/main.png"));
        dto.setSkuList(skuList);
        return dto;
    }

    /**
     * 构造单条 SKU Map 参数。
     *
     * @param price    销售价（元）
     * @param cost     成本价（元）
     * @param weight   重量（kg，虚拟/电子卡券可为空）
     * @param quantity 初始库存（件）
     * @return SKU Map
     */
    private Map<String, Object> skuMap(String price, String cost, String weight, int quantity) {
        Map<String, Object> sku = new HashMap<>();
        sku.put("price", price);
        sku.put("cost", cost);
        if (weight != null) {
            sku.put("weight", weight);
        }
        sku.put("quantity", quantity);
        return sku;
    }
}
