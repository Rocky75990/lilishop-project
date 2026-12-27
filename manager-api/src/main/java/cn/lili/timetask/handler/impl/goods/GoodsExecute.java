package cn.lili.timetask.handler.impl.goods;

import cn.hutool.core.convert.Convert;
import cn.hutool.core.date.DateTime;
import cn.hutool.core.date.DateUtil;
import cn.lili.modules.goods.service.GoodsService;
import cn.lili.modules.member.service.MemberEvaluationService;
import cn.lili.timetask.handler.EveryDayExecute;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 商品定时器
 *
 * @author Chopper
 * @since 2021/3/18 3:23 下午
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GoodsExecute implements EveryDayExecute {

    /** 客户评价服务 */
    private final MemberEvaluationService memberEvaluationService;
    /** 商品服务 */
    private final GoodsService goodsService;

    /**
     * 统计商品近期评价数并兜底补偿已到点的商品定时上下架计划。
     * 两段逻辑各自隔离异常，避免评价统计异常阻塞定时上下架补偿，或补偿异常影响评价数更新。
     */
    @Override
    public void execute() {
        syncGoodsCommentCount();
        compensateOverdueScheduledGoodsMarket();
    }

    /**
     * 查询昨日至当前已上架商品的评价数量并回写商品评价数。
     */
    private void syncGoodsCommentCount() {
        try {
            // 查询上次统计到本次的评价数量
            List<Map<String, Object>> list = memberEvaluationService.memberEvaluationNum(DateUtil.yesterday(), new DateTime());
            if (list == null || list.isEmpty()) {
                return;
            }
            for (Map<String, Object> map : list) {
                goodsService.addGoodsCommentNum(Convert.toInt(map.get("num").toString()), map.get("goods_id").toString());
            }
        } catch (Exception e) {
            log.warn("商品评价数量统计执行失败", e);
        }
    }

    /**
     * 兜底补偿已到点但尚未执行的商品定时上架/下架计划，
     * 保障尚未执行增量定时任务 SQL 补丁的存量实例也能通过已启用的 GoodsExecute 周期自愈。
     */
    private void compensateOverdueScheduledGoodsMarket() {
        try {
            int compensated = goodsService.compensateOverdueScheduledGoodsMarket();
            if (compensated > 0) {
                log.info("商品定时任务兜底补偿定时上下架完成，处理商品数：{}", compensated);
            }
        } catch (Exception e) {
            log.warn("商品定时任务兜底补偿定时上下架失败", e);
        }
    }
}
