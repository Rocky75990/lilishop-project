package cn.lili.modules.statistics.serviceimpl;

import cn.hutool.core.text.CharSequenceUtil;
import cn.lili.common.utils.CurrencyUtil;
import cn.lili.modules.order.cart.entity.enums.DeliveryMethodEnum;
import cn.lili.modules.payment.entity.enums.PaymentMethodEnum;
import cn.lili.modules.statistics.entity.dto.StatisticsQueryParam;
import cn.lili.modules.statistics.entity.vo.BusinessCompositionDataVO;
import cn.lili.modules.statistics.entity.vo.OrderOverviewVO;
import cn.lili.modules.statistics.entity.vo.OverViewDataVO;
import cn.lili.modules.statistics.entity.vo.OverViewMetricVO;
import cn.lili.modules.statistics.entity.vo.SourceDataVO;
import cn.lili.modules.statistics.service.OrderStatisticsService;
import cn.lili.modules.statistics.service.OverViewStatisticsService;
import cn.lili.modules.statistics.util.StatisticsDateUtil;
import cn.lili.modules.wallet.service.RechargeService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 营业概况统计业务层实现
 *
 * @author Bulbasaur
 * @since 2025/08/25 7:07 下午
 */
@Service
@RequiredArgsConstructor
public class OverViewStatisticsServiceImpl implements OverViewStatisticsService {

    /** 充值订单服务 */
    private final RechargeService rechargeService;
    /** 订单统计服务 */
    private final OrderStatisticsService orderStatisticsService;

    @Override
    public OverViewDataVO getOverViewDataVO(StatisticsQueryParam statisticsQueryParam) {
        Date[] dates = StatisticsDateUtil.getDateArray(statisticsQueryParam);
        Date[] previousDates = StatisticsDateUtil.getPreviousDateArray(dates);
        String storeId = statisticsQueryParam != null ? statisticsQueryParam.getStoreId() : null;

        PeriodMetrics current = calcPeriodMetrics(dates, storeId);
        PeriodMetrics previous = calcPeriodMetrics(previousDates, storeId);

        OverViewDataVO overViewDataVO = new OverViewDataVO();
        overViewDataVO.setIncome(OverViewMetricVO.of(current.income, previous.income));
        overViewDataVO.setTurnover(OverViewMetricVO.of(current.turnover, previous.turnover));
        overViewDataVO.setDiscount(OverViewMetricVO.of(current.discount, previous.discount));
        overViewDataVO.setIncomeNoStoreValue(OverViewMetricVO.of(current.incomeNoStoreValue, previous.incomeNoStoreValue));
        overViewDataVO.setPayOrderNum(OverViewMetricVO.of(current.payOrderNum, previous.payOrderNum));
        overViewDataVO.setRecharge(OverViewMetricVO.of(current.recharge, previous.recharge));
        overViewDataVO.setRechargeUse(OverViewMetricVO.of(current.rechargeUse, previous.rechargeUse));
        return overViewDataVO;
    }

    @Override
    public List<SourceDataVO> getSourceDataVOList(StatisticsQueryParam statisticsQueryParam) {
        Date[] dates = StatisticsDateUtil.getDateArray(statisticsQueryParam);
        String storeId = statisticsQueryParam != null ? statisticsQueryParam.getStoreId() : null;
        List<SourceDataVO> sourceDataVOList = new ArrayList<>();
        //微信
        sourceDataVOList.add(buildSourceDataVO(dates, PaymentMethodEnum.WECHAT, storeId));
        //支付宝
        sourceDataVOList.add(buildSourceDataVO(dates, PaymentMethodEnum.ALIPAY, storeId));
        //线下支付
        sourceDataVOList.add(buildSourceDataVO(dates, PaymentMethodEnum.BANK_TRANSFER, storeId));
        //余额
        sourceDataVOList.add(buildSourceDataVO(dates, PaymentMethodEnum.WALLET, storeId));
        return sourceDataVOList;
    }

    @Override
    public BusinessCompositionDataVO businessCompositionDataVO(StatisticsQueryParam statisticsQueryParam) {
        Date[] dates = StatisticsDateUtil.getDateArray(statisticsQueryParam);
        String storeId = statisticsQueryParam != null ? statisticsQueryParam.getStoreId() : null;
        BusinessCompositionDataVO businessCompositionDataVO = new BusinessCompositionDataVO();
        //-----订单分类构成-----
        businessCompositionDataVO.setStoreSelf(nullToZero(orderStatisticsService.getPayOrderPrice(dates, null, DeliveryMethodEnum.SELF_PICK_UP, storeId)));
        businessCompositionDataVO.setExpress(nullToZero(orderStatisticsService.getPayOrderPrice(dates, null, DeliveryMethodEnum.LOGISTICS, storeId)));
        businessCompositionDataVO.setOnline(nullToZero(orderStatisticsService.getPayOrderPrice(dates, null, DeliveryMethodEnum.VIRTUAL, storeId)));

        //-----营业收入-----
        //商品销售
        BigDecimal income = nullToZero(orderStatisticsService.getGoodsPrice(dates, storeId));
        businessCompositionDataVO.setIncome(income);
        //运费
        BigDecimal freight = nullToZero(orderStatisticsService.getFreight(dates, storeId));
        businessCompositionDataVO.setFreight(freight);
        //商品返现（分销返佣）
        BigDecimal incomeBack = nullToZero(orderStatisticsService.getDistribution(dates, storeId));
        businessCompositionDataVO.setIncomeBack(incomeBack);
        //商品销售+费用构成
        businessCompositionDataVO.setIncomeComposition(
                CurrencyUtil.subDecimal(CurrencyUtil.addMoney(income, freight), incomeBack));

        //-----退款统计-----
        //退款订单笔数
        businessCompositionDataVO.setRefundOrderNum(orderStatisticsService.getRefundNum(dates, storeId));
        //退款金额
        businessCompositionDataVO.setRefund(nullToZero(orderStatisticsService.getRefundPrice(dates, storeId)));
        //退款率
        businessCompositionDataVO.setRefundRate(orderStatisticsService.getRefundRate(dates, storeId));

        //-----消费指标-----
        //支付金额
        OrderOverviewVO overview = orderStatisticsService.overview(statisticsQueryParam);
        BigDecimal payAmount = overview.getPaymentAmount();
        businessCompositionDataVO.setPay(payAmount);
        //折后笔单价
        long paymentOrderNum = overview.getPaymentOrderNum() != null ? overview.getPaymentOrderNum() : 0L;
        businessCompositionDataVO.setPrice(paymentOrderNum > 0
                ? CurrencyUtil.divDecimal(payAmount, BigDecimal.valueOf(paymentOrderNum), 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO);
        //支付人数
        businessCompositionDataVO.setPayNum(overview.getPaymentsNum());
        //折后客单价
        long paymentsNum = overview.getPaymentsNum() != null ? overview.getPaymentsNum() : 0L;
        businessCompositionDataVO.setPriceNum(paymentsNum > 0
                ? CurrencyUtil.divDecimal(payAmount, BigDecimal.valueOf(paymentsNum), 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO);

        return businessCompositionDataVO;
    }

    /**
     * 计算单个周期的营业概况指标（支持按店铺过滤；筛选单店时不含平台级钱包充值）
     *
     * @param dates   统计起止时间数组
     * @param storeId 店铺ID，为空表示全平台
     * @return 周期营业指标
     */
    private PeriodMetrics calcPeriodMetrics(Date[] dates, String storeId) {
        PeriodMetrics metrics = new PeriodMetrics();
        //营业收入不含充值：订单扣除退款折扣后金额（不含储值充值）
        metrics.incomeNoStoreValue = nullToZero(orderStatisticsService.getPayOrderPrice(dates, null, null, storeId));
        //优惠金额
        metrics.discount = nullToZero(orderStatisticsService.getDiscountPrice(dates, storeId));
        //营业额 = 营业收入不含充值 + 优惠金额
        metrics.turnover = CurrencyUtil.addMoney(metrics.incomeNoStoreValue, metrics.discount);
        //支付订单数
        metrics.payOrderNum = orderStatisticsService.getPayOrderNum(dates, storeId);
        //新增充值金额：平台钱包充值不归属单店，按店铺过滤时记为 0
        metrics.recharge = CharSequenceUtil.isBlank(storeId)
                ? nullToZero(rechargeService.getRecharge(dates, null))
                : BigDecimal.ZERO;
        //营业收入 = 营业收入不含充值 + 新增充值
        metrics.income = CurrencyUtil.addMoney(metrics.incomeNoStoreValue, metrics.recharge);
        //使用储值本金：余额支付且扣除退款
        metrics.rechargeUse = nullToZero(orderStatisticsService.getPayOrderPrice(dates, PaymentMethodEnum.WALLET, null, storeId));
        return metrics;
    }

    /**
     * 按支付方式构建收款构成项，使用十进制累加营业收入与新增储值金额（支持按店铺过滤）
     *
     * @param dates   统计时间范围
     * @param method  支付方式枚举
     * @param storeId 店铺ID，为空表示全平台
     * @return 收款构成视图对象
     */
    private SourceDataVO buildSourceDataVO(Date[] dates, PaymentMethodEnum method, String storeId) {
        SourceDataVO vo = new SourceDataVO();
        vo.setPayType(method.paymentName());
        BigDecimal income = nullToZero(orderStatisticsService.getPayOrderPrice(dates, method, null, storeId));
        BigDecimal recharge = CharSequenceUtil.isBlank(storeId)
                ? nullToZero(rechargeService.getRecharge(dates, method))
                : BigDecimal.ZERO;
        vo.setIncome(income);
        vo.setRecharge(recharge);
        vo.setTotal(CurrencyUtil.addMoney(income, recharge));
        return vo;
    }

    /**
     * 金额空值兜底为 0
     *
     * @param value 原始金额
     * @return 非空金额
     */
    private BigDecimal nullToZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    /**
     * 周期营业概况聚合中间对象
     */
    private static class PeriodMetrics {
        BigDecimal income;
        BigDecimal turnover;
        BigDecimal discount;
        BigDecimal incomeNoStoreValue;
        Long payOrderNum;
        BigDecimal recharge;
        BigDecimal rechargeUse;
    }
}
