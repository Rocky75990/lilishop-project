package cn.lili.trigger.executor;

import cn.lili.modules.goods.entity.dos.Goods;
import cn.lili.modules.goods.entity.enums.GoodsStatusEnum;
import cn.lili.modules.goods.service.GoodsService;
import cn.lili.modules.member.service.MemberEvaluationService;
import cn.lili.timetask.handler.impl.goods.GoodsExecute;
import cn.lili.timetask.handler.impl.goods.GoodsScheduledMarketExecute;
import cn.lili.trigger.message.GoodsMarketMessage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 商品定时上下架触发执行器与每分钟兜底补偿任务单元测试。
 *
 * @author Bulbasaur
 * @since 2026-12-21
 */
class GoodsMarketTimeTriggerExecutorTest {

    @Test
    @DisplayName("定时上架执行器在计划时间一致时调用无登录态定时执行方法")
    void upperExecutorCallsSystemScheduledMarketMethodWhenTriggerTimeMatches() {
        GoodsService goodsService = mock(GoodsService.class);
        long triggerMs = 1797837780000L;
        Goods goods = new Goods();
        goods.setId("goods-1");
        goods.setScheduledUpperTime(new Date(triggerMs));
        when(goodsService.listByIds(List.of("goods-1"))).thenReturn(List.of(goods));

        GoodsUpperTimeTriggerExecutor executor = new GoodsUpperTimeTriggerExecutor(goodsService);
        executor.execute(new GoodsMarketMessage(List.of("goods-1"), "下午时段保洁服务定时上架", triggerMs));

        verify(goodsService).executeScheduledGoodsMarket(List.of("goods-1"), GoodsStatusEnum.UPPER, "下午时段保洁服务定时上架");
        verify(goodsService, never()).updateGoodsMarketAble(anyList(), org.mockito.ArgumentMatchers.any(), anyString());
    }

    @Test
    @DisplayName("定时上架执行器在计划时间被修改或取消后跳过旧任务")
    void upperExecutorSkipsStaleTaskWhenScheduleChanged() {
        GoodsService goodsService = mock(GoodsService.class);
        Goods goods = new Goods();
        goods.setId("goods-1");
        goods.setScheduledUpperTime(new Date(1797837900000L));
        when(goodsService.listByIds(List.of("goods-1"))).thenReturn(List.of(goods));

        GoodsUpperTimeTriggerExecutor executor = new GoodsUpperTimeTriggerExecutor(goodsService);
        executor.execute(new GoodsMarketMessage(List.of("goods-1"), "旧计划", 1797837780000L));

        verify(goodsService, never()).executeScheduledGoodsMarket(anyList(), org.mockito.ArgumentMatchers.any(), anyString());
    }

    @Test
    @DisplayName("定时下架执行器在计划时间一致时调用无登录态定时执行方法")
    void downExecutorCallsSystemScheduledMarketMethodWhenTriggerTimeMatches() {
        GoodsService goodsService = mock(GoodsService.class);
        long triggerMs = 1797841380000L;
        Goods goods = new Goods();
        goods.setId("goods-2");
        goods.setScheduledDownTime(new Date(triggerMs));
        when(goodsService.listByIds(List.of("goods-2"))).thenReturn(List.of(goods));

        GoodsDownTimeTriggerExecutor executor = new GoodsDownTimeTriggerExecutor(goodsService);
        executor.execute(new GoodsMarketMessage(List.of("goods-2"), null, triggerMs));

        verify(goodsService).executeScheduledGoodsMarket(List.of("goods-2"), GoodsStatusEnum.DOWN, "定时下架");
        verify(goodsService, never()).updateGoodsMarketAble(anyList(), org.mockito.ArgumentMatchers.any(), anyString());
    }

    @Test
    @DisplayName("每分钟兜底任务委托商品服务补偿到期定时上下架计划")
    void scheduledMarketExecuteDelegatesToGoodsService() {
        GoodsService goodsService = mock(GoodsService.class);
        when(goodsService.compensateOverdueScheduledGoodsMarket()).thenReturn(1);

        GoodsScheduledMarketExecute task = new GoodsScheduledMarketExecute(goodsService);
        task.execute();

        verify(goodsService).compensateOverdueScheduledGoodsMarket();
    }

    @Test
    @DisplayName("GoodsExecute 同步评价数后执行到期定时上下架补偿，且两段异常互不阻塞")
    void goodsExecuteIsolatesCommentSyncAndScheduledMarketCompensation() {
        MemberEvaluationService evaluationService = mock(MemberEvaluationService.class);
        GoodsService goodsService = mock(GoodsService.class);
        when(evaluationService.memberEvaluationNum(any(), any()))
                .thenReturn(List.of(Map.of("goods_id", "g-1", "num", 3)));
        when(goodsService.compensateOverdueScheduledGoodsMarket()).thenThrow(new RuntimeException("mock err"));

        GoodsExecute goodsExecute = new GoodsExecute(evaluationService, goodsService);
        goodsExecute.execute();

        verify(goodsService).addGoodsCommentNum(3, "g-1");
        verify(goodsService).compensateOverdueScheduledGoodsMarket();

        MemberEvaluationService failingEval = mock(MemberEvaluationService.class);
        GoodsService secondGoodsService = mock(GoodsService.class);
        when(failingEval.memberEvaluationNum(any(), any())).thenThrow(new RuntimeException("eval err"));

        new GoodsExecute(failingEval, secondGoodsService).execute();
        verify(secondGoodsService).compensateOverdueScheduledGoodsMarket();
    }
}
