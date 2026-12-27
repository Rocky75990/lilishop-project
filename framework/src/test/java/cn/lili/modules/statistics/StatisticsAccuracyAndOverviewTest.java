package cn.lili.modules.statistics;

import cn.lili.cache.Cache;
import cn.lili.cache.CachePrefix;
import cn.lili.common.properties.StatisticsProperties;
import cn.lili.common.vo.PageVO;
import cn.lili.modules.goods.service.CategoryService;
import cn.lili.modules.order.cart.entity.enums.DeliveryMethodEnum;
import cn.lili.modules.order.order.entity.dos.Order;
import cn.lili.modules.order.order.entity.dos.OrderItem;
import cn.lili.modules.order.order.entity.dos.StoreFlow;
import cn.lili.modules.order.order.entity.dto.PriceDetailDTO;
import cn.lili.modules.order.order.entity.enums.FlowTypeEnum;
import cn.lili.modules.order.order.entity.enums.PayStatusEnum;
import cn.lili.modules.order.order.service.OrderItemService;
import cn.lili.modules.order.trade.entity.vo.DepositQueryVO;
import cn.lili.modules.payment.entity.enums.PaymentMethodEnum;
import cn.lili.modules.statistics.entity.dto.SalesReportQueryParam;
import cn.lili.modules.statistics.entity.dto.StatisticsQueryParam;
import cn.lili.modules.statistics.entity.enums.SearchTypeEnum;
import cn.lili.modules.statistics.entity.vo.BusinessCompositionDataVO;
import cn.lili.modules.statistics.entity.vo.OrderOverviewVO;
import cn.lili.modules.statistics.entity.vo.OverViewDataVO;
import cn.lili.modules.statistics.entity.vo.SalesOrderDetailReportVO;
import cn.lili.modules.statistics.mapper.OrderStatisticsMapper;
import cn.lili.modules.statistics.mapper.PlatformViewMapper;
import cn.lili.modules.statistics.mapper.SalesReportMapper;
import cn.lili.modules.statistics.mapper.StoreFlowStatisticsMapper;
import cn.lili.modules.statistics.service.MemberStatisticsService;
import cn.lili.modules.statistics.service.OrderStatisticsService;
import cn.lili.modules.statistics.service.PlatformViewService;
import cn.lili.modules.statistics.service.StoreFlowStatisticsService;
import cn.lili.modules.statistics.serviceimpl.OrderStatisticsServiceImpl;
import cn.lili.modules.statistics.serviceimpl.OverViewStatisticsServiceImpl;
import cn.lili.modules.statistics.serviceimpl.PlatformViewServiceImpl;
import cn.lili.modules.statistics.serviceimpl.SalesReportServiceImpl;
import cn.lili.modules.statistics.serviceimpl.StoreFlowStatisticsServiceImpl;
import cn.lili.modules.statistics.util.StatisticsSuffix;
import cn.lili.modules.store.service.StoreService;
import cn.lili.modules.wallet.entity.dos.WalletLog;
import cn.lili.modules.wallet.mapper.WalletLogMapper;
import cn.lili.modules.wallet.service.RechargeService;
import cn.lili.modules.wallet.serviceimpl.WalletLogServiceImpl;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 统计与财务对账口径回归测试：
 * 覆盖已支付订单隔离、多品订单去重计数、平台券补贴入账对称性、营业概况按店铺筛选、卖家今日 UV 缓存键以及报表枚举汉化与默认排序。
 *
 * @author Bulbasaur
 * @since 2026-12-22
 */
@ExtendWith(MockitoExtension.class)
class StatisticsAccuracyAndOverviewTest {

    /** 订单统计数据访问层模拟对象 */
    @Mock
    private OrderStatisticsMapper orderStatisticsMapper;
    /** 平台流量统计服务模拟对象 */
    @Mock
    private PlatformViewService platformViewService;
    /** 店铺流水统计服务模拟对象 */
    @Mock
    private StoreFlowStatisticsService storeFlowStatisticsService;
    /** 订单项服务模拟对象 */
    @Mock
    private OrderItemService orderItemService;
    /** 店铺流水统计数据访问层模拟对象 */
    @Mock
    private StoreFlowStatisticsMapper storeFlowStatisticsMapper;
    /** 商品分类服务模拟对象 */
    @Mock
    private CategoryService categoryService;
    /** 平台流量数据访问层模拟对象 */
    @Mock
    private PlatformViewMapper platformViewMapper;
    /** 统计配置属性模拟对象 */
    @Mock
    private StatisticsProperties statisticsProperties;
    /** 会员统计服务模拟对象 */
    @Mock
    private MemberStatisticsService memberStatisticsService;
    /** 缓存客户端模拟对象 */
    @Mock
    private Cache<Object> cache;
    /** 充值服务模拟对象 */
    @Mock
    private RechargeService rechargeService;
    /** 订单统计服务模拟对象 */
    @Mock
    private OrderStatisticsService orderStatisticsService;
    /** 销售报表数据访问层模拟对象 */
    @Mock
    private SalesReportMapper salesReportMapper;
    /** 店铺服务模拟对象 */
    @Mock
    private StoreService storeService;
    /** 钱包流水数据访问层模拟对象 */
    @Mock
    private WalletLogMapper walletLogMapper;

    /**
     * 验证订单统计查询条件强制限定 o.pay_status = PAID 且透传 storeId，防止未付款或已关闭订单计入付款数与收入。
     */
    @Test
    void orderStatisticsQueriesEnforcePaidStatusAndStoreFilter() {
        OrderStatisticsServiceImpl service = new OrderStatisticsServiceImpl(
                orderStatisticsMapper, platformViewService, storeFlowStatisticsService, orderItemService);
        Date[] dates = new Date[]{new Date(1700000000000L), new Date(1700086400000L)};

        when(orderStatisticsMapper.getPayOrderNum(any())).thenReturn(3L);
        when(orderStatisticsMapper.getPayOrderPrice(any())).thenReturn(new BigDecimal("199.00"));

        long payNum = service.getPayOrderNum(dates, "store-88");
        BigDecimal payPrice = service.getPayOrderPrice(dates, PaymentMethodEnum.WALLET, DeliveryMethodEnum.LOGISTICS, "store-88");

        assertEquals(3L, payNum);
        assertEquals(new BigDecimal("199.00"), payPrice);

        ArgumentCaptor<QueryWrapper> numCaptor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(orderStatisticsMapper).getPayOrderNum(numCaptor.capture());
        String numSql = numCaptor.getValue().getCustomSqlSegment();
        assertTrue(numSql.contains("o.pay_status"), "必须限定主表支付状态，当前 SQL: " + numSql);
        assertTrue(numSql.contains("o.store_id"), "传入店铺ID时必须按店铺过滤，当前 SQL: " + numSql);
        assertTrue(numCaptor.getValue().getParamNameValuePairs().containsValue(PayStatusEnum.PAID.name()));
        assertTrue(numCaptor.getValue().getParamNameValuePairs().containsValue("store-88"));

        ArgumentCaptor<QueryWrapper> priceCaptor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(orderStatisticsMapper).getPayOrderPrice(priceCaptor.capture());
        String priceSql = priceCaptor.getValue().getCustomSqlSegment();
        assertTrue(priceSql.contains("o.pay_status"), "支付金额查询必须限定已支付，当前 SQL: " + priceSql);
        assertTrue(priceSql.contains("o.store_id"), "支付金额查询必须透传店铺过滤，当前 SQL: " + priceSql);
        assertTrue(priceSql.contains("o.payment_method"), "应附带支付方式过滤，当前 SQL: " + priceSql);
        assertTrue(priceSql.contains("o.delivery_method"), "应附带配送方式过滤，当前 SQL: " + priceSql);
    }

    /**
     * 验证店铺流水概览中付款订单数与退单数按 order_sn 去重，避免多 SKU 订单被重复计为多笔。
     */
    @Test
    void storeFlowOverviewCountsDistinctOrderSnForPaymentsAndRefunds() {
        StoreFlowStatisticsServiceImpl service = new StoreFlowStatisticsServiceImpl(
                storeFlowStatisticsMapper, orderStatisticsMapper, categoryService);
        Date[] dates = new Date[]{new Date(1700000000000L), new Date(1700086400000L)};
        StatisticsQueryParam param = new StatisticsQueryParam();
        param.setStoreId("store-88");

        when(orderStatisticsMapper.selectMaps(any()))
                .thenReturn(List.of(Map.of("num", 4L, "price", new BigDecimal("500.00"))))
                .thenReturn(List.of(Map.of("num", 2L)));
        when(storeFlowStatisticsMapper.selectMaps(any()))
                .thenReturn(List.of(Map.of("num", 3L, "price", new BigDecimal("420.00"))))
                .thenReturn(List.of(Map.of("num", 1L, "price", new BigDecimal("100.00"))));
        when(storeFlowStatisticsMapper.countPayersByStore(eq("store-88"), any(), any())).thenReturn(2L);

        OrderOverviewVO vo = new OrderOverviewVO();
        service.overview(dates, vo, param);

        assertEquals(3L, vo.getPaymentOrderNum());
        assertEquals(new BigDecimal("420.00"), vo.getPaymentAmount());
        assertEquals(1L, vo.getRefundOrderNum());
        assertEquals(new BigDecimal("100.00"), vo.getRefundOrderPrice());

        ArgumentCaptor<QueryWrapper> flowCaptor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(storeFlowStatisticsMapper, times(2)).selectMaps(flowCaptor.capture());
        for (QueryWrapper captured : flowCaptor.getAllValues()) {
            String selectSql = captured.getSqlSelect();
            assertTrue(selectSql != null && selectSql.contains("COUNT(DISTINCT order_sn)"),
                    "流水统计必须按 order_sn 去重，当前 SELECT: " + selectSql);
            assertFalse(selectSql.contains("COUNT(0)"), "不应按 SKU 明细行数 COUNT(0) 计数");
        }
    }

    /**
     * 验证普通平台优惠券订单生成 PAY 流水时，billPrice 包含平台券补贴 siteCouponCommission，与退款倒扣口径保持对称。
     */
    @Test
    void storeFlowPayBillPriceIncludesPlatformCouponSubsidy() {
        Order order = new Order();
        order.setSn("O_COUPON_001");
        order.setStoreId("store-88");
        order.setStoreName("演示旗舰店");
        order.setMemberId("member-1");
        order.setMemberName("tester");
        order.setPaymentMethod(PaymentMethodEnum.WALLET.name());

        PriceDetailDTO priceDetail = new PriceDetailDTO();
        priceDetail.setOriginalPrice(new BigDecimal("100.00"));
        priceDetail.setGoodsPrice(new BigDecimal("100.00"));
        priceDetail.setCouponPrice(new BigDecimal("15.00"));
        priceDetail.setFlowPrice(new BigDecimal("85.00"));
        priceDetail.setPlatFormCommission(new BigDecimal("5.00"));
        priceDetail.setDistributionCommission(BigDecimal.ZERO);
        priceDetail.setBillPrice(new BigDecimal("80.00"));
        priceDetail.setSiteCouponPrice(new BigDecimal("15.00"));
        // siteCouponPoint 在 PriceDetailDTO 中表示店铺承担比例（20%），平台承担 80% 即 12.00 元
        priceDetail.setSiteCouponPoint(20D);
        priceDetail.setSiteCouponCommission(new BigDecimal("12.00"));

        OrderItem orderItem = new OrderItem();
        orderItem.setSn("OI_COUPON_001");
        orderItem.setOrderSn("O_COUPON_001");
        orderItem.setGoodsId("goods-1");
        orderItem.setGoodsName("测试商品");
        orderItem.setSkuId("sku-1");
        orderItem.setNum(1);
        orderItem.setFlowPrice(new BigDecimal("85.00"));
        orderItem.setPriceDetailDTO(priceDetail);
        orderItem.setPriceDetail(com.alibaba.fastjson2.JSON.toJSONString(priceDetail));

        StoreFlow payFlow = new StoreFlow(order, orderItem, FlowTypeEnum.PAY);
        // 实付 85.00 - 佣金 5.00 + 平台券补贴 12.00 = 92.00
        assertEquals(0, new BigDecimal("92.00").compareTo(payFlow.getBillPrice()));
        assertEquals(0, new BigDecimal("12.00").compareTo(payFlow.getSiteCouponCommission()));
    }

    /**
     * 验证平台营业概况传入 storeId 时，顶部指标、收款构成、订单分类与收入/退款明细全部透传 storeId，且单店口径不含平台钱包充值。
     */
    @Test
    void overviewStatisticsPropagatesStoreIdAndExcludesPlatformRecharge() {
        OverViewStatisticsServiceImpl service = new OverViewStatisticsServiceImpl(rechargeService, orderStatisticsService);
        StatisticsQueryParam param = new StatisticsQueryParam();
        param.setSearchType(SearchTypeEnum.TODAY.name());
        param.setStoreId("store-88");

        when(orderStatisticsService.getPayOrderPrice(any(), isNull(), isNull(), eq("store-88")))
                .thenReturn(new BigDecimal("300.00"));
        when(orderStatisticsService.getPayOrderPrice(any(), eq(PaymentMethodEnum.WALLET), isNull(), eq("store-88")))
                .thenReturn(new BigDecimal("300.00"));
        when(orderStatisticsService.getDiscountPrice(any(), eq("store-88"))).thenReturn(new BigDecimal("20.00"));
        when(orderStatisticsService.getPayOrderNum(any(), eq("store-88"))).thenReturn(2L);

        OverViewDataVO overView = service.getOverViewDataVO(param);
        assertEquals(new BigDecimal("300.00"), overView.getIncome().getCurrent());
        assertEquals(new BigDecimal("320.00"), overView.getTurnover().getCurrent());
        assertEquals(BigDecimal.ZERO, overView.getRecharge().getCurrent());
        assertEquals(2L, overView.getPayOrderNum().getCurrent().longValue());
        verify(rechargeService, never()).getRecharge(any(), any());

        OrderOverviewVO orderOverview = new OrderOverviewVO();
        orderOverview.setPaymentAmount(new BigDecimal("300.00"));
        orderOverview.setPaymentOrderNum(2L);
        orderOverview.setPaymentsNum(1L);
        when(orderStatisticsService.overview(param)).thenReturn(orderOverview);
        when(orderStatisticsService.getPayOrderPrice(any(), isNull(), eq(DeliveryMethodEnum.SELF_PICK_UP), eq("store-88")))
                .thenReturn(BigDecimal.ZERO);
        when(orderStatisticsService.getPayOrderPrice(any(), isNull(), eq(DeliveryMethodEnum.LOGISTICS), eq("store-88")))
                .thenReturn(new BigDecimal("300.00"));
        when(orderStatisticsService.getPayOrderPrice(any(), isNull(), eq(DeliveryMethodEnum.VIRTUAL), eq("store-88")))
                .thenReturn(BigDecimal.ZERO);
        when(orderStatisticsService.getGoodsPrice(any(), eq("store-88"))).thenReturn(new BigDecimal("320.00"));
        when(orderStatisticsService.getFreight(any(), eq("store-88"))).thenReturn(BigDecimal.ZERO);
        when(orderStatisticsService.getDistribution(any(), eq("store-88"))).thenReturn(BigDecimal.ZERO);
        when(orderStatisticsService.getRefundNum(any(), eq("store-88"))).thenReturn(0L);
        when(orderStatisticsService.getRefundPrice(any(), eq("store-88"))).thenReturn(BigDecimal.ZERO);
        when(orderStatisticsService.getRefundRate(any(), eq("store-88"))).thenReturn(0D);

        BusinessCompositionDataVO composition = service.businessCompositionDataVO(param);
        assertEquals(new BigDecimal("300.00"), composition.getExpress());
        assertEquals(new BigDecimal("320.00"), composition.getIncome());
        assertEquals(new BigDecimal("150.00"), composition.getPrice());
        verify(orderStatisticsService).getGoodsPrice(any(), eq("store-88"));
        verify(orderStatisticsService).getRefundNum(any(), eq("store-88"));
    }

    /**
     * 验证卖家今日 UV 查询读取 CachePrefix.STORE_UV 前缀，全平台查询保持读取 CachePrefix.UV 前缀。
     */
    @Test
    void platformViewCountUvUsesStoreUvPrefixForStoreQueries() {
        PlatformViewServiceImpl service = new PlatformViewServiceImpl(
                platformViewMapper, statisticsProperties, memberStatisticsService, cache);

        String storeKey = CachePrefix.STORE_UV.getPrefix() + StatisticsSuffix.suffix("store-88");
        String platformKey = CachePrefix.UV.getPrefix() + StatisticsSuffix.suffix();
        when(cache.counter(storeKey)).thenReturn(8L);
        when(cache.counter(platformKey)).thenReturn(25L);

        StatisticsQueryParam storeParam = new StatisticsQueryParam();
        storeParam.setSearchType(SearchTypeEnum.TODAY.name());
        storeParam.setStoreId("store-88");
        assertEquals(8, service.countUv(storeParam));

        StatisticsQueryParam platformParam = new StatisticsQueryParam();
        platformParam.setSearchType(SearchTypeEnum.TODAY.name());
        assertEquals(25, service.countUv(platformParam));

        verify(cache).counter(storeKey);
        verify(cache).counter(platformKey);
    }

    /**
     * 验证销售订单明细报表将 NOT_ACTUALLY_PAID 格式化为中文“未实际支付”，且钱包流水在未传排序字段时默认按创建时间倒序。
     */
    @Test
    void salesReportFormatsNotActuallyPaidAndWalletLogDefaultsToCreateTimeDesc() {
        SalesReportServiceImpl salesReportService = new SalesReportServiceImpl(salesReportMapper, storeService);
        SalesOrderDetailReportVO row = new SalesOrderDetailReportVO();
        row.setOrderSn("O2135248345789190145");
        row.setPaymentName("NOT_ACTUALLY_PAID");
        row.setFlowType("PAY");
        row.setClientType("PC");

        Page<SalesOrderDetailReportVO> pageResult = new Page<>(1, 10);
        pageResult.setRecords(List.of(row));
        pageResult.setTotal(1);
        when(salesReportMapper.salesOrderDetail(any(), any())).thenReturn(pageResult);

        SalesReportQueryParam queryParam = new SalesReportQueryParam();
        queryParam.setSearchType(SearchTypeEnum.TODAY.name());
        IPage<SalesOrderDetailReportVO> result = salesReportService.salesOrderDetail(queryParam, new PageVO());
        assertEquals("未实际支付", result.getRecords().get(0).getPaymentDetail());
        assertEquals("支付", result.getRecords().get(0).getFlowTypeName());

        WalletLogServiceImpl walletLogService = new WalletLogServiceImpl(walletLogMapper);
        when(walletLogMapper.selectPage(any(Page.class), any(QueryWrapper.class))).thenReturn(new Page<WalletLog>());
        walletLogService.depositLogPage(new PageVO(), new DepositQueryVO());

        ArgumentCaptor<QueryWrapper<WalletLog>> walletCaptor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(walletLogMapper).selectPage(any(Page.class), walletCaptor.capture());
        String walletSql = walletCaptor.getValue().getCustomSqlSegment();
        assertTrue(walletSql.contains("ORDER BY create_time DESC"),
                "未指定排序时钱包流水必须默认按创建时间倒序，当前 SQL: " + walletSql);
    }
}
