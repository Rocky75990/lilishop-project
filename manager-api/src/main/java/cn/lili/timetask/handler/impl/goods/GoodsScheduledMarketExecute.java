package cn.lili.timetask.handler.impl.goods;

import cn.lili.modules.goods.service.GoodsService;
import cn.lili.timetask.handler.EveryMinuteExecute;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 商品定时上下架到期兜底补偿每分钟任务。
 * 延时队列负责秒级触发，本任务负责对因服务重启、队列丢键或历史异常未执行的到期计划进行兜底补偿。
 *
 * @author Bulbasaur
 * @since 2026-12-21
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GoodsScheduledMarketExecute implements EveryMinuteExecute {

    /** 商品业务服务 */
    private final GoodsService goodsService;

    @Override
    public void execute() {
        int compensated = goodsService.compensateOverdueScheduledGoodsMarket();
        if (compensated > 0) {
            log.info("每分钟定时上下架兜底补偿执行完成，处理商品数：{}", compensated);
        }
    }
}
