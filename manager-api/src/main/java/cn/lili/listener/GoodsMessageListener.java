package cn.lili.listener;

import cn.hutool.core.text.CharSequenceUtil;
import com.alibaba.fastjson2.JSON;
import cn.lili.common.aop.annotation.RetryOperation;
import cn.lili.event.GoodsCommentCompleteEvent;
import cn.lili.modules.goods.entity.dos.Goods;
import cn.lili.modules.goods.entity.dos.GoodsSku;
import cn.lili.modules.goods.entity.dto.GoodsCompleteMessage;
import cn.lili.modules.goods.entity.enums.GoodsAuthEnum;
import cn.lili.modules.goods.service.GoodsService;
import cn.lili.modules.goods.service.GoodsSkuService;
import cn.lili.modules.member.entity.dos.FootPrint;
import cn.lili.modules.member.entity.dos.MemberEvaluation;
import cn.lili.modules.member.service.FootprintService;
import cn.lili.modules.member.service.GoodsCollectionService;
import cn.lili.modules.promotion.service.PromotionService;
import cn.lili.modules.search.entity.dos.GoodsIndex;
import cn.lili.modules.search.service.GoodsIndexService;
import cn.lili.modules.search.spi.GoodsSearchEngineRegistry;
import cn.lili.message.QueueMessage;
import cn.lili.rocketmq.tags.GoodsTagsEnum;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 商品消息
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class GoodsMessageListener {

    /** 商品服务 */
    private final GoodsService goodsService;
    /** 商品 SKU 服务 */
    private final GoodsSkuService goodsSkuService;
    /** 会员浏览足迹服务 */
    private final FootprintService footprintService;
    /** 会员商品收藏服务 */
    private final GoodsCollectionService goodsCollectionService;
    /** 商品评价完成事件处理器列表 */
    private final List<GoodsCommentCompleteEvent> goodsCommentCompleteEvents;
    /** 促销活动服务 */
    private final PromotionService promotionService;
    /** 商品索引构建服务 */
    private final GoodsIndexService goodsIndexService;
    /** 搜索引擎 SPI 注册中心（增量同步入口，mysql 引擎下为空实现） */
    private final GoodsSearchEngineRegistry goodsSearchEngineRegistry;

    @RetryOperation
    public void onMessage(QueueMessage messageExt) {
        switch (GoodsTagsEnum.valueOf(messageExt.getTags())) {
            case VIEW_GOODS:
                FootPrint footPrint = JSON.parseObject(new String(messageExt.getBody()), FootPrint.class);
                footprintService.saveFootprint(footPrint);
                break;
            case GENERATOR_GOODS_INDEX:
            case UPDATE_GOODS_INDEX:
            case UPDATE_GOODS_INDEX_FIELD:
            case RESET_GOODS_INDEX:
            case DELETE_GOODS_INDEX_PROMOTIONS:
            case UPDATE_GOODS_INDEX_PROMOTIONS:
                // Week 2 改造：增量写入/更新搜索引擎索引（mysql 引擎下为空实现）
                syncGoodsIndex(messageExt);
                break;
            case STORE_GOODS_DELETE:
                deleteGoodsIndex(messageExt);
                break;
            case GOODS_AUDIT:
                // Week 2 改造：审核通过生成索引，拒绝则清理残留索引（WxChannelsGoodsSyncListener 继续处理微信侧联动）
                handleGoodsAudit(messageExt);
                break;
            case GOODS_DELETE:
                try {
                    String goodsIdsJsonStr = new String(messageExt.getBody());
                    promotionService.removeByGoodsIds(goodsIdsJsonStr);
                } catch (Exception e) {
                    log.error("商品删除消息，清理促销信息失败: {}", new String(messageExt.getBody()), e);
                }
                deleteGoodsIndex(messageExt);
                break;
            case DOWN:
                promotionService.removeByGoodsIds(new String(messageExt.getBody()));
                deleteGoodsIndex(messageExt);
                break;
            case SKU_DELETE:
                List<String> skuIds = JSON.parseArray(new String(messageExt.getBody()), String.class);
                goodsCollectionService.deleteSkuCollection(skuIds);
                break;
            case CATEGORY_GOODS_NAME:
                goodsService.categoryGoodsName(new String(messageExt.getBody()));
                break;
            case GOODS_COMMENT_COMPLETE:
                MemberEvaluation memberEvaluation = JSON.parseObject(new String(messageExt.getBody()), MemberEvaluation.class);
                for (GoodsCommentCompleteEvent goodsCommentCompleteEvent : goodsCommentCompleteEvents) {
                    try {
                        goodsCommentCompleteEvent.goodsComment(memberEvaluation);
                    } catch (Exception e) {
                        log.error("消费商品评价完成消息失败，消息体:{}，处理器:{}", new String(messageExt.getBody()), goodsCommentCompleteEvent.getClass().getName(), e);
                    }
                }
                break;
            case BUY_GOODS_COMPLETE:
                goodsBuyComplete(messageExt);
                break;
            default:
                log.error("未知商品消息标签，消息体:{}", new String(messageExt.getBody()));
                break;
        }
    }

    /**
     * Week 2 改造：增量同步商品索引（按商品ID重建其全部 SKU 文档）。
     */
    private void syncGoodsIndex(QueueMessage message) {
        try {
            List<String> goodsIds = JSON.parseArray(new String(message.getBody()), String.class);
            if (goodsIds == null || goodsIds.isEmpty()) {
                return;
            }
            for (String goodsId : goodsIds) {
                for (GoodsSku sku : goodsSkuService.getGoodsSkuListByGoodsId(goodsId)) {
                    GoodsIndex doc = goodsIndexService.buildGoodsIndex(sku);
                    if (doc != null) {
                        goodsSearchEngineRegistry.syncIndex(doc);
                    }
                }
            }
        } catch (Exception e) {
            log.error("商品索引同步失败, tag={}", message.getTags(), e);
        }
    }

    /**
     * Week 2 改造：删除商品全部 SKU 的搜索引擎文档。
     */
    private void deleteGoodsIndex(QueueMessage message) {
        try {
            List<String> goodsIds = JSON.parseArray(new String(message.getBody()), String.class);
            if (goodsIds == null || goodsIds.isEmpty()) {
                return;
            }
            for (String goodsId : goodsIds) {
                for (String skuId : goodsSkuService.getSkuIdsByGoodsId(goodsId)) {
                    goodsSearchEngineRegistry.syncDelete(skuId);
                }
            }
        } catch (Exception e) {
            log.error("商品索引删除失败, tag={}", message.getTags(), e);
        }
    }

    /**
     * Week 2 改造：审核联动——通过则生成索引，拒绝则清理。
     */
    private void handleGoodsAudit(QueueMessage message) {
        try {
            Goods goods = JSON.parseObject(new String(message.getBody()), Goods.class);
            if (goods == null) {
                return;
            }
            if (GoodsAuthEnum.PASS.name().equals(goods.getAuthFlag())) {
                for (GoodsSku sku : goodsSkuService.getGoodsSkuListByGoodsId(goods.getId())) {
                    GoodsIndex doc = goodsIndexService.buildGoodsIndex(sku);
                    if (doc != null) {
                        goodsSearchEngineRegistry.syncIndex(doc);
                    }
                }
            } else {
                for (String skuId : goodsSkuService.getSkuIdsByGoodsId(goods.getId())) {
                    goodsSearchEngineRegistry.syncDelete(skuId);
                }
            }
        } catch (Exception e) {
            log.error("商品审核索引联动失败, tag={}", message.getTags(), e);
        }
    }

    private void goodsBuyComplete(QueueMessage messageExt) {
        String goodsCompleteMessageStr = new String(messageExt.getBody());
        List<GoodsCompleteMessage> goodsCompleteMessageList = JSON.parseArray(goodsCompleteMessageStr, GoodsCompleteMessage.class);
        for (GoodsCompleteMessage goodsCompleteMessage : goodsCompleteMessageList) {
            Goods goods = goodsService.getById(goodsCompleteMessage.getGoodsId());
            if (goods != null) {
                if (goods.getBuyCount() == null) {
                    goods.setBuyCount(0);
                }
                int buyCount = goods.getBuyCount() + goodsCompleteMessage.getBuyNum();
                goodsService.updateGoodsBuyCount(goodsCompleteMessage.getGoodsId(), buyCount);
            } else {
                log.error("商品Id为[{}]的商品不存在，无法更新购买数", goodsCompleteMessage.getGoodsId());
            }
            GoodsSku goodsSku = goodsSkuService.getById(goodsCompleteMessage.getSkuId());
            if (goodsSku != null) {
                if (goodsSku.getBuyCount() == null) {
                    goodsSku.setBuyCount(0);
                }
                int buyCount = goodsSku.getBuyCount() + goodsCompleteMessage.getBuyNum();
                goodsSkuService.updateGoodsSkuBuyCount(goodsSku.getId(), buyCount);
            } else {
                log.error("商品SkuId为[{}]的SKU不存在，无法更新购买数", goodsCompleteMessage.getSkuId());
            }
        }
    }
}
