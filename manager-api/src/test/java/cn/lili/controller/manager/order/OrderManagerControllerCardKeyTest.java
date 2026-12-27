package cn.lili.controller.manager.order;

import cn.lili.common.vo.ResultMessage;
import cn.lili.modules.goods.service.CardKeyService;
import cn.lili.modules.order.order.entity.dos.Order;
import cn.lili.modules.order.order.entity.vo.OrderDetailVO;
import cn.lili.modules.order.order.service.OrderPackageService;
import cn.lili.modules.order.order.service.OrderPriceService;
import cn.lili.modules.order.order.service.OrderService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 运营后台订单详情接口电子卡券卡密补全单元测试。
 * 验证 {@link OrderManagerController#detail(String)} 返回详情前调用 {@link CardKeyService#enrichOrderDetail(OrderDetailVO)}，
 * 避免运营端电子卡券订单详情误显示「卡密尚未发放」。
 *
 * @author Bulbasaur
 * @since 2026-12-22
 */
@ExtendWith(MockitoExtension.class)
class OrderManagerControllerCardKeyTest {

    @InjectMocks
    private OrderManagerController controller;

    @Mock
    private OrderService orderService;

    @Mock
    private OrderPriceService orderPriceService;

    @Mock
    private OrderPackageService orderPackageService;

    @Mock
    private CardKeyService cardKeyService;

    @Test
    @DisplayName("运营后台查询订单详情时委托 CardKeyService 补全电子卡券卡密与满赠卡券明细")
    void detailEnrichesCardKeysForManagerOrderDetail() {
        String orderSn = "O-MANAGER-001";
        OrderDetailVO detail = new OrderDetailVO();
        detail.setOrder(new Order());
        when(orderService.queryDetail(orderSn)).thenReturn(detail);

        ResultMessage<OrderDetailVO> result = controller.detail(orderSn);

        assertSame(detail, result.getResult());
        verify(orderService).queryDetail(orderSn);
        verify(cardKeyService).enrichOrderDetail(detail);
    }
}
