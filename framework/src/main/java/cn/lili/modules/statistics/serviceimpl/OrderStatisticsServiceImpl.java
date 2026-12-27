package cn.lili.modules.statistics.serviceimpl;

import cn.hutool.core.text.CharSequenceUtil;
import cn.lili.common.security.context.UserContext;
import cn.lili.common.security.enums.UserEnums;
import cn.lili.common.utils.CurrencyUtil;
import cn.lili.common.utils.StringUtils;
import cn.lili.common.vo.PageVO;
import cn.lili.modules.order.cart.entity.enums.DeliveryMethodEnum;
import cn.lili.modules.order.order.entity.dos.Order;
import cn.lili.modules.order.order.entity.dos.OrderItem;
import cn.lili.modules.order.order.entity.dto.PriceDetailDTO;
import cn.lili.modules.order.order.entity.enums.OrderTypeEnum;
import cn.lili.modules.order.order.entity.enums.PayStatusEnum;
import cn.lili.modules.order.order.entity.enums.RefundStatusEnum;
import cn.lili.modules.order.order.entity.vo.OrderSimpleVO;
import cn.lili.modules.order.order.service.OrderItemService;
import cn.lili.modules.payment.entity.enums.PaymentMethodEnum;
import cn.lili.modules.statistics.entity.dto.StatisticsQueryParam;
import cn.lili.modules.statistics.entity.vo.OrderOverviewVO;
import cn.lili.modules.statistics.entity.vo.OrderStatisticsDataVO;
import cn.lili.modules.statistics.entity.vo.TradeTrendVO;
import cn.lili.modules.statistics.mapper.OrderStatisticsMapper;
import cn.lili.modules.statistics.service.OrderStatisticsService;
import cn.lili.modules.statistics.service.PlatformViewService;
import cn.lili.modules.statistics.service.StoreFlowStatisticsService;
import cn.lili.modules.statistics.util.StatisticsDateUtil;
import cn.lili.mybatis.util.PageUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 订单统计业务层实现
 *
 * @author Bulbasaur
 * @since 2020/12/9 17:16
 */
@Service
@RequiredArgsConstructor
public class OrderStatisticsServiceImpl implements OrderStatisticsService {

    /** 订单统计数据访问层 */
    private final OrderStatisticsMapper orderStatisticsMapper;
    /** 平台流量统计服务 */
    private final PlatformViewService platformViewService;
    /** 店铺流水统计服务 */
    private final StoreFlowStatisticsService storeFlowStatisticsService;
    /** 订单子项服务 */
    private final OrderItemService orderItemService;

    @Override
    public OrderOverviewVO overview(StatisticsQueryParam statisticsQueryParam) {
        Date[] dates = StatisticsDateUtil.getDateArray(statisticsQueryParam);

        OrderOverviewVO orderOverviewVO = new OrderOverviewVO();
        // 组织统计初始化
        storeFlowStatisticsService.overview(dates, orderOverviewVO, statisticsQueryParam);
        // 访客数
        Integer uv = platformViewService.countUv(statisticsQueryParam);
        if (uv != null) {
            orderOverviewVO.setUvNum(uv.longValue());
        }

        // 数据运算（转换率，比例相关）
        conversionRateOperation(orderOverviewVO);
        return orderOverviewVO;
    }

    @Override
    public long orderNum(String orderStatus) {
        LambdaQueryWrapper<Order> queryWrapper = new LambdaQueryWrapper<>();
        // 指定状态的履约待办仍包含奖品；不指定状态的销售总数排除奖品。
        queryWrapper.apply(CharSequenceUtil.isEmpty(orderStatus), "COALESCE(order_promotion_type, '') <> {0}", "LOTTERY");
        queryWrapper.eq(CharSequenceUtil.isNotEmpty(orderStatus), Order::getOrderStatus, orderStatus);
        queryWrapper.eq(CharSequenceUtil.equals(Objects.requireNonNull(UserContext.getCurrentUser()).getRole().name(), UserEnums.STORE.name()),
                Order::getStoreId, UserContext.requireCurrentStoreId());
        return orderStatisticsMapper.selectCount(queryWrapper);
    }

    @Override
    public long orderNum(String paymentMethod, Date[] dates) {
        LambdaQueryWrapper<Order> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.apply("COALESCE(order_promotion_type, '') <> {0}", "LOTTERY");
        queryWrapper.eq(CharSequenceUtil.isNotEmpty(paymentMethod), Order::getPaymentMethod, paymentMethod);
        queryWrapper.between(Order::getCreateTime, dates[0], dates[1]);
        return orderStatisticsMapper.selectCount(queryWrapper);
    }

    @Override
    public BigDecimal getDiscountPrice(Date[] dates) {
        return getDiscountPrice(dates, null);
    }

    @Override
    public BigDecimal getDiscountPrice(Date[] dates, String storeId) {
        // 参数校验
        if (dates == null || dates.length < 2) {
            return BigDecimal.ZERO;
        }

        // 仅统计已支付且未全部退款的非抽奖订单项，支持按店铺过滤
        QueryWrapper<Object> queryWrapper = buildPaidOrderItemWrapper(dates, storeId, false, true);
        List<OrderItem> orderItems = orderStatisticsMapper.listPaidOrderItems(queryWrapper);
        if (orderItems == null || orderItems.isEmpty()) {
            return BigDecimal.ZERO;
        }

        BigDecimal totalDiscountPrice = BigDecimal.ZERO;
        for (OrderItem orderItem : orderItems) {
            PriceDetailDTO priceDetailDTO = orderItem.getPriceDetailDTO();
            if (priceDetailDTO == null) {
                continue;
            }

            BigDecimal itemDiscountPrice = calculateItemDiscountPrice(priceDetailDTO);
            if (RefundStatusEnum.NO_REFUND.name().equals(orderItem.getIsRefund())) {
                // 未退款：计算全部优惠金额
                totalDiscountPrice = CurrencyUtil.addMoney(totalDiscountPrice, itemDiscountPrice);
            } else {
                // 部分退款：按比例计算剩余优惠金额
                BigDecimal remainingDiscountPrice = calculateRemainingDiscountPrice(
                        itemDiscountPrice, orderItem.getNum(), orderItem.getReturnGoodsNumber());
                totalDiscountPrice = CurrencyUtil.addMoney(totalDiscountPrice, remainingDiscountPrice);
            }
        }
        return totalDiscountPrice;
    }

    @Override
    public long getPayOrderNum(Date[] dates) {
        return getPayOrderNum(dates, null);
    }

    @Override
    public long getPayOrderNum(Date[] dates, String storeId) {
        QueryWrapper<Object> queryWrapper = buildPaidOrderItemWrapper(dates, storeId, false, true);
        Long count = orderStatisticsMapper.getPayOrderNum(queryWrapper);
        return count == null ? 0L : count;
    }

    @Override
    public BigDecimal getPayOrderPrice(Date[] dates, PaymentMethodEnum paymentMethodEnum, DeliveryMethodEnum deliveryMethodEnum) {
        return getPayOrderPrice(dates, paymentMethodEnum, deliveryMethodEnum, null);
    }

    @Override
    public BigDecimal getPayOrderPrice(Date[] dates, PaymentMethodEnum paymentMethodEnum, DeliveryMethodEnum deliveryMethodEnum, String storeId) {
        // 仅统计已支付未全部退款的非抽奖订单净额，排除未付款和已关闭订单
        QueryWrapper<Object> queryWrapper = buildPaidOrderItemWrapper(dates, storeId, false, true);

        if (Objects.nonNull(paymentMethodEnum)) {
            queryWrapper.eq("o.payment_method", paymentMethodEnum.name());
        }
        if (Objects.nonNull(deliveryMethodEnum)) {
            if (DeliveryMethodEnum.VIRTUAL.equals(deliveryMethodEnum)) {
                queryWrapper.eq("o.order_type", OrderTypeEnum.VIRTUAL.name());
            } else {
                queryWrapper.eq("o.delivery_method", deliveryMethodEnum.name());
            }
        }
        return orderStatisticsMapper.getPayOrderPrice(queryWrapper);
    }

    @Override
    public BigDecimal getGoodsPrice(Date[] dates) {
        return getGoodsPrice(dates, null);
    }

    @Override
    public BigDecimal getGoodsPrice(Date[] dates, String storeId) {
        QueryWrapper<Object> queryWrapper = buildPaidOrderItemWrapper(dates, storeId, false, true);
        return orderStatisticsMapper.getGoodsPrice(queryWrapper);
    }

    @Override
    public BigDecimal getFreight(Date[] dates) {
        return getFreight(dates, null);
    }

    @Override
    public BigDecimal getFreight(Date[] dates, String storeId) {
        QueryWrapper<Object> queryWrapper = buildPaidOrderItemWrapper(dates, storeId, false, true);
        List<OrderItem> orderItems = orderStatisticsMapper.listPaidOrderItems(queryWrapper);
        BigDecimal freight = BigDecimal.ZERO;
        if (orderItems == null) {
            return freight;
        }
        for (OrderItem orderItem : orderItems) {
            PriceDetailDTO priceDetailDTO = orderItem.getPriceDetailDTO();
            if (priceDetailDTO != null) {
                freight = CurrencyUtil.addMoney(freight, priceDetailDTO.getFreightPrice());
            }
        }
        return freight;
    }

    @Override
    public BigDecimal getDistribution(Date[] dates) {
        return getDistribution(dates, null);
    }

    @Override
    public BigDecimal getDistribution(Date[] dates, String storeId) {
        QueryWrapper<Object> queryWrapper = buildPaidOrderItemWrapper(dates, storeId, false, true);
        List<OrderItem> orderItems = orderStatisticsMapper.listPaidOrderItems(queryWrapper);
        BigDecimal distributionCommission = BigDecimal.ZERO;
        if (orderItems == null) {
            return distributionCommission;
        }
        for (OrderItem orderItem : orderItems) {
            PriceDetailDTO priceDetailDTO = orderItem.getPriceDetailDTO();
            if (priceDetailDTO != null) {
                distributionCommission = CurrencyUtil.addMoney(distributionCommission, priceDetailDTO.getDistributionCommission());
            }
        }
        return distributionCommission;
    }

    @Override
    public Long getRefundNum(Date[] dates) {
        return getRefundNum(dates, null);
    }

    @Override
    public Long getRefundNum(Date[] dates, String storeId) {
        QueryWrapper<Object> queryWrapper = buildPaidOrderItemWrapper(dates, storeId, true, false);
        Long count = orderStatisticsMapper.getPayOrderNum(queryWrapper);
        return count == null ? 0L : count;
    }

    @Override
    public BigDecimal getRefundPrice(Date[] dates) {
        return getRefundPrice(dates, null);
    }

    @Override
    public BigDecimal getRefundPrice(Date[] dates, String storeId) {
        QueryWrapper<Object> queryWrapper = buildPaidOrderItemWrapper(dates, storeId, true, false);
        return orderStatisticsMapper.getRefundPrice(queryWrapper);
    }

    @Override
    public Double getRefundRate(Date[] dates) {
        return getRefundRate(dates, null);
    }

    @Override
    public Double getRefundRate(Date[] dates, String storeId) {
        QueryWrapper<Object> queryWrapper = buildPaidOrderItemWrapper(dates, storeId, false, false);
        Long orderNum = orderStatisticsMapper.getPayOrderNum(queryWrapper);
        if (orderNum == null || orderNum <= 0L) {
            return 0D;
        }
        return CurrencyUtil.mul(CurrencyUtil.div(this.getRefundNum(dates, storeId), orderNum), 100);
    }

    @Override
    public List<OrderStatisticsDataVO> statisticsChart(StatisticsQueryParam statisticsQueryParam) {
        Date[] dates = StatisticsDateUtil.getDateArray(statisticsQueryParam);
        QueryWrapper queryWrapper = new QueryWrapper();
        // 已支付
        queryWrapper.eq("pay_status", PayStatusEnum.PAID.name());
        // 选择商家判定
        queryWrapper.eq(StringUtils.isNotEmpty(statisticsQueryParam.getStoreId()), "store_id", statisticsQueryParam.getStoreId());
        // 查询时间区间
        queryWrapper.between("create_time", dates[0], dates[1]);
        // 格式化时间
        queryWrapper.groupBy("DATE_FORMAT(create_time,'%Y-%m-%d')");
        List<OrderStatisticsDataVO> orderStatisticsDataVOS = orderStatisticsMapper.getOrderStatisticsData(queryWrapper);
        Calendar calendar = Calendar.getInstance();
        calendar.setTime(dates[0]);

        List<OrderStatisticsDataVO> result = new ArrayList<>();
        // 时间判定，将数据填充好；如果当前的时间在结束时间之前
        while (calendar.getTime().before(dates[1])) {
            OrderStatisticsDataVO item = null;
            // 判定是否已经有这一天的数据
            for (OrderStatisticsDataVO orderStatisticsDataVO : orderStatisticsDataVOS) {
                if (orderStatisticsDataVO.getCreateTime().equals(calendar.getTime())) {
                    item = orderStatisticsDataVO;
                }
            }
            // 如果数据不存在，则进行数据填充
            if (item == null) {
                item = new OrderStatisticsDataVO();
                item.setPrice(BigDecimal.ZERO);
                item.setCreateTime(calendar.getTime());
            }
            result.add(item);
            // 增加时间
            calendar.set(Calendar.DAY_OF_MONTH, calendar.get(Calendar.DAY_OF_MONTH) + 1);
        }
        return result;
    }

    @Override
    public IPage<OrderSimpleVO> getStatistics(StatisticsQueryParam statisticsQueryParam, PageVO pageVO) {
        QueryWrapper<OrderSimpleVO> queryWrapper = new QueryWrapper<>();
        Date[] dates = StatisticsDateUtil.getDateArray(statisticsQueryParam);
        queryWrapper.between("o.create_time", dates[0], dates[1]);
        queryWrapper.eq(StringUtils.isNotEmpty(statisticsQueryParam.getStoreId()),
                "o.store_id", statisticsQueryParam.getStoreId());
        queryWrapper.eq("o.delete_flag", false);
        queryWrapper.groupBy("o.id");
        queryWrapper.orderByDesc("o.id");
        return orderStatisticsMapper.queryByParams(PageUtil.initPage(pageVO), queryWrapper);
    }

    @Override
    public List<TradeTrendVO> tradeTrend(StatisticsQueryParam statisticsQueryParam) {
        Date[] dates = StatisticsDateUtil.getDateArray(statisticsQueryParam);

        QueryWrapper orderQw = Wrappers.query();
        orderQw.between("create_time", dates[0], dates[1]);
        orderQw.eq(StringUtils.isNotEmpty(statisticsQueryParam.getStoreId()), "store_id", statisticsQueryParam.getStoreId());
        orderQw.groupBy("DATE_FORMAT(create_time,'%Y-%m-%d')");
        List<Map<String, Object>> orderGroup = orderStatisticsMapper.groupOrderByDay(orderQw);

        QueryWrapper payQw = Wrappers.query();
        payQw.between("payment_time", dates[0], dates[1]);
        payQw.eq("pay_status", PayStatusEnum.PAID.name());
        payQw.eq(StringUtils.isNotEmpty(statisticsQueryParam.getStoreId()), "store_id", statisticsQueryParam.getStoreId());
        payQw.groupBy("DATE_FORMAT(payment_time,'%Y-%m-%d')");
        List<Map<String, Object>> payGroup = orderStatisticsMapper.groupPaymentByDay(payQw);

        QueryWrapper refundQw = Wrappers.query();
        refundQw.eq("service_status", "COMPLETE");
        refundQw.apply("IFNULL(refund_time, update_time) BETWEEN {0} AND {1}", dates[0], dates[1]);
        refundQw.eq(StringUtils.isNotEmpty(statisticsQueryParam.getStoreId()), "store_id", statisticsQueryParam.getStoreId());
        refundQw.groupBy("DATE_FORMAT(IFNULL(refund_time, update_time),'%Y-%m-%d')");
        List<Map<String, Object>> refundGroup = orderStatisticsMapper.groupRefundByDay(refundQw);

        Map<String, TradeTrendVO> dayMap = new LinkedHashMap<>();
        Calendar calendar = Calendar.getInstance();
        calendar.setTime(dates[0]);
        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        while (!calendar.getTime().after(dates[1])) {
            String key = cn.hutool.core.date.DateUtil.formatDate(calendar.getTime());
            TradeTrendVO vo = new TradeTrendVO();
            vo.setDate(calendar.getTime());
            dayMap.put(key, vo);
            calendar.add(Calendar.DAY_OF_MONTH, 1);
        }
        fillTradeTrend(dayMap, orderGroup, true, false);
        fillTradeTrend(dayMap, payGroup, false, true);
        fillTradeRefund(dayMap, refundGroup);
        return new ArrayList<>(dayMap.values());
    }

    /**
     * 构建关联订单主表的已支付订单项统计条件，统一过滤未付款、已关闭及抽奖履约单，并支持按店铺筛选。
     *
     * @param dates            统计起止时间数组
     * @param storeId          店铺ID，为空表示全平台
     * @param onlyAllRefund    true 时仅筛选全部退款订单项
     * @param excludeAllRefund true 时排除全部退款订单项
     * @return 统计查询条件包装器
     */
    private QueryWrapper<Object> buildPaidOrderItemWrapper(Date[] dates, String storeId, boolean onlyAllRefund, boolean excludeAllRefund) {
        QueryWrapper<Object> queryWrapper = Wrappers.query();
        queryWrapper.eq("o.pay_status", PayStatusEnum.PAID.name());
        queryWrapper.apply("COALESCE(oi.promotion_type, '') <> {0}", "LOTTERY");
        queryWrapper.apply("COALESCE(o.order_promotion_type, '') <> {0}", "LOTTERY");
        queryWrapper.between("oi.create_time", dates[0], dates[1]);
        if (CharSequenceUtil.isNotBlank(storeId)) {
            queryWrapper.eq("o.store_id", storeId);
        }
        if (onlyAllRefund) {
            queryWrapper.eq("oi.is_refund", RefundStatusEnum.ALL_REFUND.name());
        } else if (excludeAllRefund) {
            queryWrapper.ne("oi.is_refund", RefundStatusEnum.ALL_REFUND.name());
        }
        return queryWrapper;
    }

    /**
     * 计算并回填下单、付款及整体转化率百分比
     *
     * @param orderOverviewVO 订单统计视图
     */
    private void conversionRateOperation(OrderOverviewVO orderOverviewVO) {
        // 下单转换率 订单数/UV
        Double orderConversionRate = CurrencyUtil.div(orderOverviewVO.getOrderNum(), orderOverviewVO.getUvNum(), 4);
        if (orderConversionRate > 1) {
            orderConversionRate = 1d;
        }
        orderOverviewVO.setOrderConversionRate(CurrencyUtil.mul(orderConversionRate, 100) + "%");
        // 付款转换率 付款订单数/订单数
        Double paymentsConversionRate = CurrencyUtil.div(orderOverviewVO.getPaymentOrderNum(), orderOverviewVO.getOrderNum(), 4);
        if (paymentsConversionRate > 1) {
            paymentsConversionRate = 1d;
        }
        orderOverviewVO.setPaymentsConversionRate(CurrencyUtil.mul(paymentsConversionRate, 100) + "%");
        // 整体转换率 付款数/UV
        Double overallConversionRate = CurrencyUtil.div(orderOverviewVO.getPaymentOrderNum(), orderOverviewVO.getUvNum(), 4);
        if (overallConversionRate > 1) {
            overallConversionRate = 1d;
        }
        orderOverviewVO.setOverallConversionRate(CurrencyUtil.mul(overallConversionRate, 100) + "%");
    }

    /**
     * 计算单个订单项的优惠总金额（元）
     *
     * @param priceDetailDTO 订单项价格明细快照
     * @return 优惠金额（元）
     */
    private BigDecimal calculateItemDiscountPrice(PriceDetailDTO priceDetailDTO) {
        return CurrencyUtil.addMoney(priceDetailDTO.getDiscountPrice(), priceDetailDTO.getCouponPrice());
    }

    /**
     * 按剩余未退货数量比例计算部分退款后的剩余优惠金额（元）
     *
     * @param totalDiscountPrice 原始优惠总金额（元）
     * @param totalNum           下单商品总数量
     * @param returnNum          已退货商品数量
     * @return 剩余有效优惠金额（元）
     */
    private BigDecimal calculateRemainingDiscountPrice(BigDecimal totalDiscountPrice, Integer totalNum, Integer returnNum) {
        if (totalNum == null || totalNum <= 0 || returnNum == null || returnNum < 0) {
            return totalDiscountPrice;
        }

        int remainingNum = totalNum - returnNum;
        if (remainingNum <= 0) {
            return BigDecimal.ZERO;
        }

        // 按剩余数量比例计算优惠金额
        BigDecimal ratio = CurrencyUtil.divDecimal(BigDecimal.valueOf(remainingNum), BigDecimal.valueOf(totalNum), 4, RoundingMode.HALF_UP);
        return CurrencyUtil.mulDecimal(totalDiscountPrice, ratio).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * 将按天聚合的下单或支付统计结果回填到交易趋势映射表
     *
     * @param dayMap 按日期索引的交易趋势映射表
     * @param rows   数据库按日聚合行
     * @param order  是否回填下单数与下单金额
     * @param pay    是否回填支付订单数与支付金额
     */
    private void fillTradeTrend(Map<String, TradeTrendVO> dayMap, List<Map<String, Object>> rows, boolean order, boolean pay) {
        if (rows == null) {
            return;
        }
        for (Map<String, Object> row : rows) {
            String day = String.valueOf(row.get("create_time"));
            TradeTrendVO vo = dayMap.get(day);
            if (vo == null) {
                continue;
            }
            Long num = row.get("order_num") == null ? 0L : Long.valueOf(row.get("order_num").toString());
            BigDecimal price = row.get("price") == null ? BigDecimal.ZERO : new BigDecimal(row.get("price").toString());
            if (order) {
                vo.setOrderNum(num);
                vo.setOrderAmount(price);
            }
            if (pay) {
                vo.setPaymentOrderNum(num);
                vo.setPaymentAmount(price);
            }
        }
    }

    /**
     * 将按天聚合的退款统计结果回填到交易趋势映射表
     *
     * @param dayMap 按日期索引的交易趋势映射表
     * @param rows   数据库按日退款聚合行
     */
    private void fillTradeRefund(Map<String, TradeTrendVO> dayMap, List<Map<String, Object>> rows) {
        if (rows == null) {
            return;
        }
        for (Map<String, Object> row : rows) {
            String day = String.valueOf(row.get("create_time"));
            TradeTrendVO vo = dayMap.get(day);
            if (vo == null) {
                continue;
            }
            vo.setRefundOrderNum(row.get("order_num") == null ? 0L : Long.valueOf(row.get("order_num").toString()));
            vo.setRefundOrderPrice(row.get("price") == null ? BigDecimal.ZERO : new BigDecimal(row.get("price").toString()));
        }
    }
}
