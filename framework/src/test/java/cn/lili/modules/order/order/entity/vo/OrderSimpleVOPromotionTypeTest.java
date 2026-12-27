package cn.lili.modules.order.order.entity.vo;

import cn.lili.common.enums.PromotionTypeEnum;
import cn.lili.modules.goods.entity.dos.GoodsSku;
import cn.lili.modules.order.cart.entity.dto.TradeDTO;
import cn.lili.modules.order.cart.entity.vo.CartSkuVO;
import cn.lili.modules.order.cart.entity.vo.CartVO;
import cn.lili.modules.order.cart.render.impl.FullDiscountRender;
import cn.lili.modules.order.order.entity.dto.DiscountPriceItem;
import cn.lili.modules.order.order.entity.dto.PriceDetailDTO;
import cn.lili.modules.promotion.entity.dos.FullDiscount;
import cn.lili.modules.promotion.entity.enums.FullDiscountTypeEnum;
import cn.lili.modules.promotion.entity.enums.PromotionsScopeTypeEnum;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 订单列表子单促销类型解析与满额活动子类型名称快照单元测试。
 * 验证 OrderSimpleVO 按 0x1E 正确拆分含逗号的多促销编码与赠品标识，
 * 以及满折渲染器和 DiscountPriceItem 正确记录并映射满减/满折/满赠/多件优惠名称。
 *
 * @author Bulbasaur
 * @since 2026-12-22
 */
class OrderSimpleVOPromotionTypeTest {

    @Test
    @DisplayName("OrderSimpleVO 按 ASCII 0x1E 拆分多子单 promotionType，保留单子单逗号多促销并准确透传 GIFT")
    void orderSimpleVOParsesGroupPromotionTypeWithEmbeddedCommasAndGift() {
        OrderSimpleVO vo = new OrderSimpleVO();
        vo.setGroupGoodsId("g-1,g-2,g-3");
        vo.setGroupSkuId("sku-1,sku-2,sku-3");
        vo.setGroupName("主商品,普通商品,满赠中性笔");
        vo.setGroupGoodsPrice("199.00,50.00,19.90");
        vo.setGroupNum("1,1,1");
        vo.setGroupPromotionType("FULL_DISCOUNT,COUPON\u001e\u001eGIFT");

        List<OrderItemVO> items = vo.getOrderItems();
        assertEquals(3, items.size());
        assertEquals("FULL_DISCOUNT,COUPON", items.get(0).getPromotionType());
        assertNull(items.get(1).getPromotionType());
        assertEquals("GIFT", items.get(2).getPromotionType());
    }

    @Test
    @DisplayName("DiscountPriceItem 按 activityType 准确返回满折/满赠/满减/多件优惠名称，并兼容历史空值")
    void discountPriceItemResolvesActivityTypeName() {
        assertEquals("满折", DiscountPriceItem.builder()
                .promotionTypeEnum(PromotionTypeEnum.FULL_DISCOUNT)
                .activityType(FullDiscountTypeEnum.FULL_RATE.name())
                .build().getPromotionName());
        assertEquals("满赠", DiscountPriceItem.builder()
                .promotionTypeEnum(PromotionTypeEnum.FULL_DISCOUNT)
                .activityType(FullDiscountTypeEnum.FULL_GIFT.name())
                .build().getPromotionName());
        assertEquals("满减", DiscountPriceItem.builder()
                .promotionTypeEnum(PromotionTypeEnum.FULL_DISCOUNT)
                .activityType(FullDiscountTypeEnum.FULL_MINUS.name())
                .build().getPromotionName());
        assertEquals("多件优惠", DiscountPriceItem.builder()
                .promotionTypeEnum(PromotionTypeEnum.FULL_DISCOUNT)
                .activityType("FULL_COUNT_MINUS")
                .build().getPromotionName());
        assertEquals("满减", DiscountPriceItem.builder()
                .promotionTypeEnum(PromotionTypeEnum.FULL_DISCOUNT)
                .build().getPromotionName());
    }

    @Test
    @DisplayName("FullDiscountRender 渲染满折时在 DiscountPriceItem 中保存 FULL_RATE 子类型与阶梯规则快照")
    void fullDiscountRenderRecordsFullRateActivityTypeOnDiscountItem() {
        FullDiscount fullDiscount = new FullDiscount();
        fullDiscount.setId("fd-rate-1");
        fullDiscount.setPromotionName("满300打8.5折");
        fullDiscount.setActivityType(FullDiscountTypeEnum.FULL_RATE.name());
        fullDiscount.setScopeType(PromotionsScopeTypeEnum.ALL.name());
        fullDiscount.setFullRateFlag(true);
        fullDiscount.setFullMoney(new BigDecimal("300"));
        fullDiscount.setFullRate(8.5D);

        GoodsSku sku = new GoodsSku();
        sku.setId("sku-rate-1");
        sku.setGoodsId("goods-rate-1");
        sku.setPrice(new BigDecimal("360.00"));

        CartSkuVO cartSkuVO = new CartSkuVO(sku);
        cartSkuVO.setChecked(true);
        cartSkuVO.setNum(1);
        PriceDetailDTO priceDetail = new PriceDetailDTO();
        priceDetail.setGoodsPrice(new BigDecimal("360.00"));
        cartSkuVO.setPriceDetailDTO(priceDetail);
        cartSkuVO.setPromotionMap(Map.of(PromotionTypeEnum.FULL_DISCOUNT.name() + "-fd-rate-1", fullDiscount));

        CartVO cartVO = new CartVO();
        cartVO.setSkuList(List.of(cartSkuVO));

        TradeDTO tradeDTO = new TradeDTO();
        tradeDTO.setCartList(List.of(cartVO));

        FullDiscountRender render = new FullDiscountRender(null);
        render.render(tradeDTO);

        List<DiscountPriceItem> items = cartSkuVO.getPriceDetailDTO().getDiscountPriceDetail();
        assertEquals(1, items.size());
        assertEquals(FullDiscountTypeEnum.FULL_RATE.name(), items.get(0).getActivityType());
        assertEquals("满折", items.get(0).getPromotionName());
        assertEquals(new BigDecimal("54.00"), items.get(0).getDiscountPrice());
    }
}
