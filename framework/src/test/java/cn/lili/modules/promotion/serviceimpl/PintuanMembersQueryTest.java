package cn.lili.modules.promotion.serviceimpl;

import cn.lili.common.enums.PromotionTypeEnum;
import cn.lili.common.properties.MessageTopicProperties;
import cn.lili.modules.goods.service.GoodsSkuService;
import cn.lili.modules.member.entity.dos.Member;
import cn.lili.modules.member.service.MemberService;
import cn.lili.modules.order.order.entity.dos.Order;
import cn.lili.modules.order.order.entity.dto.OrderSearchParams;
import cn.lili.modules.order.order.entity.enums.OrderStatusEnum;
import cn.lili.modules.order.order.entity.enums.PayStatusEnum;
import cn.lili.modules.order.order.service.OrderService;
import cn.lili.modules.promotion.entity.dos.Pintuan;
import cn.lili.modules.promotion.entity.vos.PintuanMemberVO;
import cn.lili.modules.promotion.mapper.PintuanMapper;
import cn.lili.modules.promotion.service.PromotionConflictService;
import cn.lili.modules.promotion.service.PromotionGoodsService;
import cn.lili.modules.promotion.support.PromotionLifecycleSupport;
import cn.lili.trigger.interfaces.TimeTrigger;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * 拼团商品详情「拼购列表」查询条件与成员去重回归测试：
 * 验证查询团长根订单时 parentOrderSn="" 同时匹配数据库 NULL 与空字符串，避免 H5 开团后列表返回空数组。
 *
 * @author Bulbasaur
 * @since 2026-12-22
 */
@ExtendWith(MockitoExtension.class)
class PintuanMembersQueryTest {

    /** 拼团数据访问层模拟对象 */
    @Mock
    private PintuanMapper pintuanMapper;
    /** 促销生命周期支撑组件模拟对象 */
    @Mock
    private PromotionLifecycleSupport promotionLifecycle;
    /** 促销商品服务模拟对象 */
    @Mock
    private PromotionGoodsService promotionGoodsService;
    /** 促销冲突校验服务模拟对象 */
    @Mock
    private PromotionConflictService promotionConflictService;
    /** 商品规格服务模拟对象 */
    @Mock
    private GoodsSkuService goodsSkuService;
    /** 会员服务模拟对象 */
    @Mock
    private MemberService memberService;
    /** 订单服务模拟对象 */
    @Mock
    private OrderService orderService;
    /** 延时任务触发器模拟对象 */
    @Mock
    private TimeTrigger timeTrigger;
    /** 消息主题配置模拟对象 */
    @Mock
    private MessageTopicProperties messageTopicProperties;

    /**
     * 验证 OrderSearchParams 传入 parentOrderSn="" 时生成 (o.parent_order_sn IS NULL OR o.parent_order_sn = '') 条件，
     * 传入具体父单号时仍精确按等值过滤。
     */
    @Test
    void orderSearchParamsMatchesBothNullAndEmptyParentOrderSnForRootOrders() {
        OrderSearchParams rootParams = new OrderSearchParams();
        rootParams.setOrderStatus(OrderStatusEnum.PAID.name());
        rootParams.setPromotionId("2135241925565075457");
        rootParams.setOrderPromotionType(PromotionTypeEnum.PINTUAN.name());
        rootParams.setParentOrderSn("");
        rootParams.setMemberId("");

        QueryWrapper<Order> rootWrapper = rootParams.queryWrapper();
        String rootSql = rootWrapper.getCustomSqlSegment();
        assertTrue(rootSql.contains("o.parent_order_sn IS NULL"), "团长根订单条件必须包含 IS NULL，当前 SQL: " + rootSql);
        assertTrue(rootSql.contains("o.parent_order_sn ="), "团长根订单条件必须兼容空字符串，当前 SQL: " + rootSql);

        OrderSearchParams childParams = new OrderSearchParams();
        childParams.setParentOrderSn("O2135365237782732801");
        String childSql = childParams.queryWrapper().getCustomSqlSegment();
        assertFalse(childSql.contains("IS NULL"), "查询子单时不应包含 IS NULL，当前 SQL: " + childSql);
        assertTrue(childSql.contains("o.parent_order_sn ="), "查询子单必须按父单号等值过滤，当前 SQL: " + childSql);
    }

    /**
     * 验证 getPintuanMember 正确返回待成团团长信息，对多明细行重复订单号自动去重且过滤空会员。
     */
    @Test
    void getPintuanMemberReturnsOpenLeaderOrdersAndDeduplicatesByOrderSn() {
        PintuanServiceImpl service = new PintuanServiceImpl(
                pintuanMapper, promotionLifecycle, promotionGoodsService,
                promotionConflictService, goodsSkuService, memberService,
                orderService, timeTrigger, messageTopicProperties);

        Pintuan pintuan = new Pintuan();
        pintuan.setId("2135241925565075457");
        pintuan.setRequiredNum(2);
        when(promotionLifecycle.getById(pintuanMapper, "2135241925565075457")).thenReturn(pintuan);

        Order leaderOrder = new Order();
        leaderOrder.setSn("O2135365237782732801");
        leaderOrder.setMemberId("member-1");
        leaderOrder.setOrderStatus(OrderStatusEnum.PAID.name());
        leaderOrder.setParentOrderSn(null);

        Order duplicateJoinRow = new Order();
        duplicateJoinRow.setSn("O2135365237782732801");
        duplicateJoinRow.setMemberId("member-1");
        duplicateJoinRow.setOrderStatus(OrderStatusEnum.PAID.name());

        when(orderService.queryListByParams(any(OrderSearchParams.class)))
                .thenReturn(List.of(leaderOrder, duplicateJoinRow));
        when(orderService.queryCountByPromotion(
                eq(PromotionTypeEnum.PINTUAN.name()),
                eq(PayStatusEnum.PAID.name()),
                eq("O2135365237782732801"),
                eq("O2135365237782732801")))
                .thenReturn(1L);
        when(orderService.getBySn("O2135365237782732801")).thenReturn(leaderOrder);

        Member leader = new Member();
        leader.setId("member-1");
        leader.setNickName("用户298029");
        leader.setFace("https://example.com/avatar.png");
        when(memberService.getById("member-1")).thenReturn(leader);

        List<PintuanMemberVO> result = service.getPintuanMember("2135241925565075457");
        assertEquals(1, result.size());
        assertEquals("O2135365237782732801", result.get(0).getOrderSn());
        assertEquals(2L, result.get(0).getGroupNum());
        assertEquals(1L, result.get(0).getGroupedNum());
        assertEquals(1L, result.get(0).getToBeGroupedNum());
    }
}
