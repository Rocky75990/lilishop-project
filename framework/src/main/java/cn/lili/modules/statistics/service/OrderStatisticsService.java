package cn.lili.modules.statistics.service;

import cn.lili.common.vo.PageVO;
import cn.lili.modules.order.cart.entity.enums.DeliveryMethodEnum;
import cn.lili.modules.order.order.entity.vo.OrderSimpleVO;
import cn.lili.modules.payment.entity.enums.PaymentMethodEnum;
import cn.lili.modules.statistics.entity.dto.StatisticsQueryParam;
import cn.lili.modules.statistics.entity.vo.OrderOverviewVO;
import cn.lili.modules.statistics.entity.vo.OrderStatisticsDataVO;
import cn.lili.modules.statistics.entity.vo.TradeTrendVO;
import com.baomidou.mybatisplus.core.metadata.IPage;

import java.math.BigDecimal;
import java.util.Date;
import java.util.List;

/**
 * 订单统计业务层
 *
 * @author Bulbasaur
 * @since 2020/12/9 11:06
 */
public interface OrderStatisticsService {

    /**
     * 订单统计概览
     *
     * @param statisticsQueryParam
     * @return
     */
    OrderOverviewVO overview(StatisticsQueryParam statisticsQueryParam);

    /**
     * 获取订单总数量
     *
     * @param orderStatus 订单状态
     * @return 订单总数量
     */
    long orderNum(String orderStatus);
    /**
     * 获取订单总数量
     *
     * @param paymentMethod 支付方式
     * @param dates  时间
     *
     * @return 订单总数量
     */
    long orderNum(String paymentMethod, Date[] dates);

    /**
     * 获取所有优惠金额去除退款金额
     * @param dates
     * @return 优惠金额（元）
     */
    BigDecimal getDiscountPrice(Date[] dates);

    /**
     * 获取指定店铺的优惠金额（排除未付款与全部退款）
     *
     * @param dates   时间范围
     * @param storeId 店铺ID，为空表示全平台
     * @return 优惠金额（元）
     */
    default BigDecimal getDiscountPrice(Date[] dates, String storeId) {
        return getDiscountPrice(dates);
    }

    /**
     * 图表统计
     *
     * @param statisticsQueryParam 统计查询参数
     * @return 订单总数量
     */
    List<OrderStatisticsDataVO> statisticsChart(StatisticsQueryParam statisticsQueryParam);

    /**
     * 获取统计的订单
     *
     * @param statisticsQueryParam
     * @param pageVO
     * @return
     */
    IPage<OrderSimpleVO> getStatistics(StatisticsQueryParam statisticsQueryParam, PageVO pageVO);

    /**
     * 获取付款订单数量 不含全部退款
     *
     * @param dates 时间
     * @return 付款订单数量
     */
    long getPayOrderNum(Date[] dates);

    /**
     * 获取指定店铺的付款订单数量（不含未付款与全部退款）
     *
     * @param dates   时间范围
     * @param storeId 店铺ID，为空表示全平台
     * @return 付款订单数量
     */
    default long getPayOrderNum(Date[] dates, String storeId) {
        return getPayOrderNum(dates);
    }

    /**
     * 获取付款订单金额去除退款金额
     *
     * @param dates 时间
     * @param paymentMethodEnum 支付方式
     * @param deliveryMethodEnum 配送方式
     * @return 付款订单金额
     */
    BigDecimal getPayOrderPrice(Date[] dates, PaymentMethodEnum paymentMethodEnum, DeliveryMethodEnum deliveryMethodEnum);

    /**
     * 获取指定店铺的付款订单金额（不含未付款与全部退款）
     *
     * @param dates              时间范围
     * @param paymentMethodEnum  支付方式
     * @param deliveryMethodEnum 配送方式
     * @param storeId            店铺ID，为空表示全平台
     * @return 付款订单金额（元）
     */
    default BigDecimal getPayOrderPrice(Date[] dates, PaymentMethodEnum paymentMethodEnum, DeliveryMethodEnum deliveryMethodEnum, String storeId) {
        return getPayOrderPrice(dates, paymentMethodEnum, deliveryMethodEnum);
    }

    /**
     * 获取商品价格
     * @param dates 时间
     * @return
     */
    BigDecimal getGoodsPrice(Date[] dates);

    /**
     * 获取指定店铺的商品销售金额（不含未付款与全部退款）
     *
     * @param dates   时间范围
     * @param storeId 店铺ID，为空表示全平台
     * @return 商品金额（元）
     */
    default BigDecimal getGoodsPrice(Date[] dates, String storeId) {
        return getGoodsPrice(dates);
    }

    /**
     * 获取运费
     * @param dates 时间
     * @return
     */
    BigDecimal getFreight(Date[] dates);

    /**
     * 获取指定店铺的已支付订单运费总额（元）
     *
     * @param dates   时间范围
     * @param storeId 店铺ID，为空表示全平台
     * @return 运费总额（元）
     */
    default BigDecimal getFreight(Date[] dates, String storeId) {
        return getFreight(dates);
    }

    /**
     * 获取分销返佣
     * @param dates
     * @return
     */
    BigDecimal getDistribution(Date[] dates);

    /**
     * 获取指定店铺的已支付订单分销返佣总额（元）
     *
     * @param dates   时间范围
     * @param storeId 店铺ID，为空表示全平台
     * @return 分销返佣总额（元）
     */
    default BigDecimal getDistribution(Date[] dates, String storeId) {
        return getDistribution(dates);
    }

    /**
     * 获取退款订单数
     * @param dates
     * @return
     */
    Long getRefundNum(Date[] dates);

    /**
     * 获取指定店铺的退款订单数
     *
     * @param dates   时间范围
     * @param storeId 店铺ID，为空表示全平台
     * @return 退款订单数
     */
    default Long getRefundNum(Date[] dates, String storeId) {
        return getRefundNum(dates);
    }

    /**
     * 获取退款金额
     * @param dates
     * @return
     */
    BigDecimal getRefundPrice(Date[] dates);

    /**
     * 获取指定店铺的退款金额（元）
     *
     * @param dates   时间范围
     * @param storeId 店铺ID，为空表示全平台
     * @return 退款金额（元）
     */
    default BigDecimal getRefundPrice(Date[] dates, String storeId) {
        return getRefundPrice(dates);
    }

    /**
     * 获取退款率
     * @param dates
     * @return
     */
    Double getRefundRate(Date[] dates);

    /**
     * 获取指定店铺的退款率（百分比，如 12.5 表示 12.5%）
     *
     * @param dates   时间范围
     * @param storeId 店铺ID，为空表示全平台
     * @return 退款率
     */
    default Double getRefundRate(Date[] dates, String storeId) {
        return getRefundRate(dates);
    }

    /**
     * 交易趋势按日
     *
     * @param statisticsQueryParam 查询参数
     * @return 按日趋势
     */
    List<TradeTrendVO> tradeTrend(StatisticsQueryParam statisticsQueryParam);
}