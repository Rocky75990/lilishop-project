package cn.lili.modules.search.spi.elasticsearch;

import cn.lili.modules.goods.entity.dos.GoodsSku;
import cn.lili.modules.goods.mapper.GoodsSkuMapper;
import cn.lili.modules.search.entity.dos.GoodsIndex;
import cn.lili.modules.search.service.GoodsIndexService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 商品索引全量重建工具（Week 2）。
 * <p>
 * 仅当启动参数 {@code --lili.search.elasticsearch.rebuild=true} 时执行：遍历 MySQL 全部 SKU，
 * 按 {@link GoodsIndexService#buildGoodsIndex(GoodsSku)} 组装文档并批量写入 ES。
 * 与增量同步（商品消息监听）配合使用：全量重建兜底历史数据，增量同步保证实时性。
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "lili.search.elasticsearch", name = "rebuild", havingValue = "true")
public class GoodsIndexRebuildRunner implements ApplicationRunner {

    private static final int BATCH_SIZE = 200;

    private final GoodsSkuMapper goodsSkuMapper;
    private final GoodsIndexService goodsIndexService;
    private final ElasticsearchGoodsSearchEngine engine;

    @Override
    public void run(ApplicationArguments args) {
        log.info("[ES重建] 开始全量重建商品索引 ...");
        List<GoodsSku> skus = goodsSkuMapper.selectList(null);
        int indexed = 0;
        int skipped = 0;
        List<GoodsIndex> batch = new ArrayList<>(BATCH_SIZE);
        for (GoodsSku sku : skus) {
            GoodsIndex doc = goodsIndexService.buildGoodsIndex(sku);
            if (doc == null) {
                skipped++;
                continue;
            }
            batch.add(doc);
            if (batch.size() >= BATCH_SIZE) {
                engine.indexBatch(batch);
                indexed += batch.size();
                batch.clear();
                log.info("[ES重建] 进度: {}/{}", indexed, skus.size());
            }
        }
        if (!batch.isEmpty()) {
            engine.indexBatch(batch);
            indexed += batch.size();
        }
        log.info("[ES重建] 完成: 索引 {} 条, 跳过 {} 条, 共 {} SKU", indexed, skipped, skus.size());
    }
}
