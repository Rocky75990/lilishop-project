package cn.lili.modules.search.spi.elasticsearch;

import cn.hutool.core.text.CharSequenceUtil;
import cn.lili.modules.goods.entity.dto.GoodsParamsItemDTO;
import cn.lili.modules.goods.entity.dos.Goods;
import cn.lili.modules.goods.service.BrandService;
import cn.lili.modules.goods.service.GoodsService;
import cn.lili.modules.goods.support.GoodsSearchParamParser;
import cn.lili.modules.search.entity.dos.GoodsIndex;
import cn.lili.modules.search.entity.dos.GoodsSearchAttribute;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 商品索引文档补全器（Week 2.5）。
 * <p>
 * 在文档写入 ES 前补全聚合所需字段：
 * <ul>
 *   <li>brandName：按 brandId 查品牌表（全量品牌一次性缓存，避免逐条查询）；</li>
 *   <li>attrList：解析商品参数 JSON（{@code GoodsSearchParamParser}），仅保留 isIndex=1 的可检索参数，供 nested 参数聚合。</li>
 * </ul>
 * 所有写入路径（全量重建 / 增量同步 / 单条更新）统一经此补全。
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GoodsIndexEnricher {

    private final GoodsService goodsService;
    private final BrandService brandService;

    /** 品牌名缓存（品牌表数据量小，一次性装载） */
    private volatile Map<String, String> brandNameCache = null;

    public void enrich(GoodsIndex doc) {
        if (doc == null) {
            return;
        }
        if (doc.getBrandName() == null && CharSequenceUtil.isNotBlank(doc.getBrandId())) {
            doc.setBrandName(brandName(doc.getBrandId()));
        }
        if (doc.getAttrList() == null && CharSequenceUtil.isNotBlank(doc.getGoodsId())) {
            doc.setAttrList(buildAttrList(doc.getGoodsId()));
        }
    }

    private String brandName(String brandId) {
        Map<String, String> cache = brandNameCache;
        if (cache == null) {
            synchronized (this) {
                if (brandNameCache == null) {
                    Map<String, String> map = new HashMap<>();
                    try {
                        brandService.listNotDeleted().forEach(b -> {
                            if (b.getId() != null && CharSequenceUtil.isNotBlank(b.getName())) {
                                map.put(b.getId(), b.getName());
                            }
                        });
                    } catch (Exception e) {
                        log.warn("[ES补全] 加载品牌名称失败", e);
                    }
                    brandNameCache = map;
                    cache = map;
                } else {
                    cache = brandNameCache;
                }
            }
        }
        return cache.get(brandId);
    }

    private List<GoodsSearchAttribute> buildAttrList(String goodsId) {
        try {
            Goods goods = goodsService.getById(goodsId);
            if (goods == null || CharSequenceUtil.isBlank(goods.getParams())) {
                return null;
            }
            List<GoodsParamsItemDTO> params = GoodsSearchParamParser.parseIndexed(goods.getParams());
            if (params == null || params.isEmpty()) {
                return null;
            }
            List<GoodsSearchAttribute> attrs = params.stream()
                    .map(p -> new GoodsSearchAttribute(1, null, p.getParamName(), null, p.getParamValue(), p.getSort()))
                    .toList();
            return attrs.isEmpty() ? null : attrs;
        } catch (Exception e) {
            log.warn("[ES补全] 解析商品参数失败 goodsId={}", goodsId, e);
            return null;
        }
    }
}
