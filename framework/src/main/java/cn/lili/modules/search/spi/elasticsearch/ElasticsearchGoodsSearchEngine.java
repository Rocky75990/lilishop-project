package cn.lili.modules.search.spi.elasticsearch;

import cn.hutool.core.text.CharSequenceUtil;
import cn.lili.common.enums.ResultCode;
import cn.lili.common.exception.ServiceException;
import cn.lili.common.vo.PageVO;
import cn.lili.modules.search.entity.dos.GoodsIndex;
import cn.lili.modules.search.entity.dos.GoodsRelatedInfo;
import cn.lili.modules.search.entity.dto.GoodsSearchDTO;
import cn.lili.modules.search.entity.dto.ParamOptions;
import cn.lili.modules.search.entity.dto.SelectorOptions;
import cn.lili.modules.search.service.GoodsIndexService;
import cn.lili.modules.search.spi.GoodsSearchEngine;
import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.FieldValue;
import co.elastic.clients.elasticsearch._types.SortOrder;
import co.elastic.clients.elasticsearch._types.aggregations.Aggregate;
import co.elastic.clients.elasticsearch._types.aggregations.StringTermsBucket;
import co.elastic.clients.elasticsearch._types.query_dsl.BoolQuery;
import co.elastic.clients.elasticsearch.core.BulkRequest;
import co.elastic.clients.elasticsearch.core.GetResponse;
import co.elastic.clients.elasticsearch.core.SearchRequest;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.core.search.Hit;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * 商品搜索引擎 Elasticsearch 实现（Week 2 改造）。
 * <p>
 * 通过 {@link GoodsSearchEngine} SPI 插槽接入：配置 {@code lili.search.engine=elasticsearch} 后由
 * {@code GoodsSearchEngineRegistry} 自动路由，业务代码零改动。
 * <ul>
 *   <li>索引名：{@code lili_goods_index}（可配置），商品名/卖点/店铺名使用 IK 分词；</li>
 *   <li>分类/店铺分类路径按逗号拆分为多值字段，支持 term 精确过滤；</li>
 *   <li>属性参数以 nested 结构存储，支持聚合筛选；</li>
 *   <li>索引不存在时启动自动创建（ik_max_word 索引 + ik_smart 检索）。</li>
 * </ul>
 *
 * @author Week2 改造
 * @since 2026-12-24
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "lili.search", name = "engine", havingValue = ElasticsearchGoodsSearchEngine.ENGINE_NAME)
public class ElasticsearchGoodsSearchEngine implements GoodsSearchEngine {

    public static final String ENGINE_NAME = "elasticsearch";

    private final ElasticsearchClient client;
    private final ElasticsearchProperties properties;
    /** MySQL 兜底构建（检索未命中时按库内数据重建视图） */
    private final GoodsIndexService goodsIndexService;
    /** 文档补全器（品牌名 / 参数聚合，Week 2.5） */
    private final GoodsIndexEnricher enricher;

    @Override
    public String engineName() {
        return ENGINE_NAME;
    }

    // ------------------------------------------------------------------
    // 索引生命周期
    // ------------------------------------------------------------------

    /**
     * 应用就绪后确保索引与映射存在（幂等）。
     */
    @EventListener(ApplicationReadyEvent.class)
    public void ensureIndex() {
        try {
            boolean exists = client.indices().exists(e -> e.index(properties.getIndex())).value();
            if (exists) {
                log.info("[ES] 商品索引 [{}] 已存在", properties.getIndex());
                return;
            }
            client.indices().create(c -> c.index(properties.getIndex())
                    .settings(s -> s.numberOfShards("1").numberOfReplicas("0")
                            .analysis(a -> a
                                    .analyzer("ik_max_word_analyzer", an -> an.custom(cu -> cu.tokenizer("ik_max_word")))
                                    .analyzer("ik_smart_analyzer", an -> an.custom(cu -> cu.tokenizer("ik_smart")))
                                    .analyzer("comma_analyzer", an -> an.pattern(pa -> pa.pattern(",")))))
                    .mappings(m -> m
                            // 文本检索字段（IK 分词）
                            .properties("goodsName", p -> p.text(t -> t.analyzer("ik_max_word_analyzer").searchAnalyzer("ik_smart_analyzer")))
                            .properties("storeName", p -> p.text(t -> t.analyzer("ik_max_word_analyzer").searchAnalyzer("ik_smart_analyzer")))
                            .properties("sellingPoint", p -> p.text(t -> t.analyzer("ik_max_word_analyzer").searchAnalyzer("ik_smart_analyzer")))
                            .properties("brandName", p -> p.text(t -> t.analyzer("ik_max_word_analyzer").searchAnalyzer("ik_smart_analyzer")))
                            // 主键与关联字段
                            .properties("id", p -> p.keyword(k -> k))
                            .properties("goodsId", p -> p.keyword(k -> k))
                            .properties("sn", p -> p.keyword(k -> k))
                            .properties("storeId", p -> p.keyword(k -> k))
                            .properties("brandId", p -> p.keyword(k -> k))
                            .properties("categoryPath", p -> p.keyword(k -> k))
                            .properties("categoryPathIds", p -> p.text(t -> t.analyzer("comma_analyzer")))
                            .properties("categoryNamePath", p -> p.keyword(k -> k))
                            .properties("storeCategoryPath", p -> p.keyword(k -> k))
                            .properties("storeCategoryPathIds", p -> p.text(t -> t.analyzer("comma_analyzer")))
                            .properties("storeCategoryNamePath", p -> p.keyword(k -> k))
                            // 数值与布尔
                            .properties("price", p -> p.double_(d -> d))
                            .properties("marketPrice", p -> p.double_(d -> d))
                            .properties("promotionPrice", p -> p.double_(d -> d))
                            .properties("buyCount", p -> p.integer(i -> i))
                            .properties("commentNum", p -> p.integer(i -> i))
                            .properties("highPraiseNum", p -> p.integer(i -> i))
                            .properties("grade", p -> p.double_(d -> d))
                            .properties("point", p -> p.integer(i -> i))
                            .properties("recommend", p -> p.boolean_(b -> b))
                            .properties("selfOperated", p -> p.boolean_(b -> b))
                            .properties("authFlag", p -> p.keyword(k -> k))
                            .properties("marketEnable", p -> p.keyword(k -> k))
                            .properties("salesModel", p -> p.keyword(k -> k))
                            .properties("goodsType", p -> p.keyword(k -> k))
                            .properties("releaseTime", p -> p.date(d -> d))
                            // 非检索字段（只存储不索引）
                            .properties("intro", p -> p.text(t -> t.index(false)))
                            .properties("mobileIntro", p -> p.text(t -> t.index(false)))
                            .properties("small", p -> p.keyword(k -> k.index(false)))
                            .properties("thumbnail", p -> p.keyword(k -> k.index(false)))
                            .properties("brandUrl", p -> p.keyword(k -> k.index(false)))
                            .properties("goodsVideo", p -> p.keyword(k -> k.index(false)))
                            .properties("promotionMapJson", p -> p.text(t -> t.index(false)))
                            // 属性参数（nested，供筛选聚合）
                            .properties("attrList", p -> p.nested(n -> n
                                    .properties("name", np -> np.keyword(k -> k))
                                    .properties("value", np -> np.keyword(k -> k))
                                    .properties("sort", np -> np.integer(i -> i))
                                    .properties("type", np -> np.integer(i -> i)))))
            );
            log.info("[ES] 商品索引 [{}] 创建完成（IK 分词 + nested 属性）", properties.getIndex());
        } catch (Exception e) {
            log.error("[ES] 初始化商品索引失败", e);
            throw new ServiceException(ResultCode.ERROR, "Elasticsearch 商品索引初始化失败");
        }
    }

    // ------------------------------------------------------------------
    // 检索（GoodsSearchEngine 五方法）
    // ------------------------------------------------------------------

    @Override
    public Page<GoodsIndex> searchGoodsByPage(GoodsSearchDTO dto, PageVO pageVo) {
        try {
            BoolQuery.Builder bool = buildFilterQuery(dto);

            int pageNumber = pageVo.getPageNumber() == null ? 1 : pageVo.getPageNumber();
            int pageSize = pageVo.getPageSize() == null ? 10 : pageVo.getPageSize();
            int from = Math.max(pageNumber - 1, 0) * pageSize;

            SearchRequest.Builder req = new SearchRequest.Builder()
                    .index(properties.getIndex())
                    .query(q -> q.bool(bool.build()))
                    .from(from)
                    .size(pageSize)
                    .trackTotalHits(t -> t.enabled(true));
            applySort(req, pageVo, CharSequenceUtil.isNotBlank(dto.getKeyword()));

            SearchResponse<GoodsIndex> resp = client.search(req.build(), GoodsIndex.class);
            long total = resp.hits().total() == null ? 0 : resp.hits().total().value();
            List<GoodsIndex> records = resp.hits().hits().stream()
                    .map(Hit::source)
                    .filter(Objects::nonNull)
                    .toList();

            Page<GoodsIndex> page = new Page<>(pageNumber, pageSize, total);
            page.setRecords(records);
            return page;
        } catch (Exception e) {
            log.error("[ES] 商品检索失败, keyword={}", dto.getKeyword(), e);
            throw new ServiceException(ResultCode.GOODS_ERROR);
        }
    }

    @Override
    public GoodsRelatedInfo getSelector(GoodsSearchDTO dto, PageVO pageVo) {
        try {
            BoolQuery.Builder bool = buildFilterQuery(dto);
            SearchRequest req = new SearchRequest.Builder()
                    .index(properties.getIndex())
                    .query(q -> q.bool(bool.build()))
                    .size(0)
                    .aggregations("categories", a -> a.terms(t -> t.field("categoryNamePath").size(200)))
                    .aggregations("brands", a -> a.terms(t -> t.field("brandId").size(200))
                            .aggregations("brandNameTop", sub -> sub.topHits(th -> th.size(1))))
                    .aggregations("params", a -> a.nested(n -> n.path("attrList"))
                            .aggregations("byName", ab -> ab.terms(t -> t.field("attrList.name").size(100))
                                    .aggregations("byValue", vb -> vb.terms(t -> t.field("attrList.value").size(100)))))
                    .build();

            SearchResponse<Void> resp = client.search(req, Void.class);
            GoodsRelatedInfo info = new GoodsRelatedInfo();
            info.setCategories(new ArrayList<>());
            info.setBrands(new ArrayList<>());
            info.setParamOptions(new ArrayList<>());

            Aggregate catAgg = resp.aggregations().get("categories");
            if (catAgg != null && catAgg.isSterms()) {
                for (StringTermsBucket bucket : catAgg.sterms().buckets().array()) {
                    SelectorOptions option = new SelectorOptions();
                    option.setName(bucket.key().stringValue());
                    option.setValue(bucket.key().stringValue());
                    info.getCategories().add(option);
                }
            }

            Aggregate brandAgg = resp.aggregations().get("brands");
            if (brandAgg != null && brandAgg.isSterms()) {
                for (StringTermsBucket bucket : brandAgg.sterms().buckets().array()) {
                    SelectorOptions option = new SelectorOptions();
                    option.setValue(bucket.key().stringValue());
                    Aggregate topAgg = bucket.aggregations().get("brandNameTop");
                    String brandName = bucket.key().stringValue();
                    if (topAgg != null && topAgg.isTopHits() && !topAgg.topHits().hits().hits().isEmpty()) {
                        try {
                            GoodsIndex src = topAgg.topHits().hits().hits().get(0).source().to(GoodsIndex.class);
                            if (src != null && CharSequenceUtil.isNotBlank(src.getBrandName())) {
                                brandName = src.getBrandName();
                            }
                        } catch (Exception ignore) {
                            // 保持 brandId 兜底
                        }
                    }
                    option.setName(brandName);
                    info.getBrands().add(option);
                }
            }

            Aggregate paramsAgg = resp.aggregations().get("params");
            if (paramsAgg != null && paramsAgg.isNested()) {
                Aggregate byNameAgg = paramsAgg.nested().aggregations().get("byName");
                if (byNameAgg != null && byNameAgg.isSterms()) {
                    for (StringTermsBucket nameBucket : byNameAgg.sterms().buckets().array()) {
                        ParamOptions param = new ParamOptions();
                        param.setKey(nameBucket.key().stringValue());
                        List<String> values = new ArrayList<>();
                        Aggregate byValueAgg = nameBucket.aggregations().get("byValue");
                        if (byValueAgg != null && byValueAgg.isSterms()) {
                            byValueAgg.sterms().buckets().array()
                                    .forEach(v -> values.add(v.key().stringValue()));
                        }
                        param.setValues(values);
                        info.getParamOptions().add(param);
                    }
                }
            }
            return info;
        } catch (Exception e) {
            log.error("[ES] 获取搜索筛选项失败", e);
            throw new ServiceException(ResultCode.GOODS_ERROR);
        }
    }

    @Override
    public List<GoodsIndex> getGoodsBySkuIds(List<String> skuIds, PageVO pageVo) {
        if (skuIds == null || skuIds.isEmpty()) {
            return Collections.emptyList();
        }
        try {
            List<FieldValue> ids = skuIds.stream().map(FieldValue::of).toList();
            SearchRequest req = new SearchRequest.Builder()
                    .index(properties.getIndex())
                    .query(q -> q.terms(t -> t.field("_id").terms(v -> v.value(ids))))
                    .size(skuIds.size())
                    .build();
            SearchResponse<GoodsIndex> resp = client.search(req, GoodsIndex.class);
            return resp.hits().hits().stream().map(Hit::source).filter(Objects::nonNull).toList();
        } catch (Exception e) {
            log.error("[ES] 批量查询商品索引失败, count={}", skuIds.size(), e);
            throw new ServiceException(ResultCode.GOODS_ERROR);
        }
    }

    @Override
    public GoodsIndex getGoodsById(String id) {
        if (CharSequenceUtil.isBlank(id)) {
            return null;
        }
        try {
            GetResponse<GoodsIndex> resp = client.get(g -> g.index(properties.getIndex()).id(id), GoodsIndex.class);
            if (resp.found() && resp.source() != null) {
                return resp.source();
            }
        } catch (ElasticsearchException e) {
            if (e.status() != 404) {
                log.error("[ES] 查询单条商品索引失败, id={}", id, e);
            }
        } catch (Exception e) {
            log.error("[ES] 查询单条商品索引失败, id={}", id, e);
        }
        // 未命中时按 MySQL 数据重建视图（与 mysql 引擎行为一致）
        return goodsIndexService.findById(id);
    }

    // ------------------------------------------------------------------
    // 索引写入（增量同步）
    // ------------------------------------------------------------------

    @Override
    public void indexGoods(GoodsIndex goodsIndex) {
        if (goodsIndex == null || CharSequenceUtil.isBlank(goodsIndex.getId())) {
            return;
        }
        enricher.enrich(goodsIndex);
        try {
            client.index(i -> i.index(properties.getIndex()).id(goodsIndex.getId()).document(goodsIndex));
        } catch (Exception e) {
            log.error("[ES] 写入商品索引失败, skuId={}", goodsIndex.getId(), e);
            throw new ServiceException(ResultCode.ERROR, "写入商品索引失败");
        }
    }

    @Override
    public void indexBatch(List<GoodsIndex> goodsIndices) {
        if (goodsIndices == null || goodsIndices.isEmpty()) {
            return;
        }
        try {
            BulkRequest.Builder bulk = new BulkRequest.Builder();
            for (GoodsIndex doc : goodsIndices) {
                if (doc == null || CharSequenceUtil.isBlank(doc.getId())) {
                    continue;
                }
                enricher.enrich(doc);
                bulk.operations(op -> op.index(ix -> ix.index(properties.getIndex()).id(doc.getId()).document(doc)));
            }
            client.bulk(bulk.build());
        } catch (Exception e) {
            log.error("[ES] 批量写入商品索引失败, count={}", goodsIndices.size(), e);
            throw new ServiceException(ResultCode.ERROR, "批量写入商品索引失败");
        }
    }

    @Override
    public void deleteGoods(String skuId) {
        if (CharSequenceUtil.isBlank(skuId)) {
            return;
        }
        try {
            client.delete(d -> d.index(properties.getIndex()).id(skuId));
        } catch (ElasticsearchException e) {
            if (e.status() != 404) {
                log.error("[ES] 删除商品索引失败, skuId={}", skuId, e);
            }
        } catch (Exception e) {
            log.error("[ES] 删除商品索引失败, skuId={}", skuId, e);
        }
    }

    @Override
    public void deleteBatch(List<String> skuIds) {
        if (skuIds == null || skuIds.isEmpty()) {
            return;
        }
        try {
            BulkRequest.Builder bulk = new BulkRequest.Builder();
            for (String skuId : skuIds) {
                if (CharSequenceUtil.isBlank(skuId)) {
                    continue;
                }
                bulk.operations(op -> op.delete(d -> d.index(properties.getIndex()).id(skuId)));
            }
            client.bulk(bulk.build());
        } catch (Exception e) {
            log.error("[ES] 批量删除商品索引失败, count={}", skuIds.size(), e);
        }
    }

    /**
     * 搜索联想词（Week 2.5 轻量实现）：按关键词 IK 匹配商品名，返回去重后的商品名列表。
     */
    @Override
    public List<String> suggest(String keyword, int limit) {
        if (CharSequenceUtil.isBlank(keyword) || limit <= 0) {
            return Collections.emptyList();
        }
        try {
            SearchRequest req = new SearchRequest.Builder()
                    .index(properties.getIndex())
                    .query(q -> q.match(m -> m.field("goodsName").query(keyword).analyzer("ik_smart_analyzer")))
                    .size(Math.min(limit * 3, 50))
                    .build();
            SearchResponse<GoodsIndex> resp = client.search(req, GoodsIndex.class);
            return resp.hits().hits().stream()
                    .map(Hit::source)
                    .filter(Objects::nonNull)
                    .map(GoodsIndex::getGoodsName)
                    .filter(CharSequenceUtil::isNotBlank)
                    .distinct()
                    .limit(limit)
                    .toList();
        } catch (Exception e) {
            log.warn("[ES] 搜索联想查询失败, keyword={}", keyword, e);
            return Collections.emptyList();
        }
    }

    // ------------------------------------------------------------------
    // 私有工具
    // ------------------------------------------------------------------

    /**
     * 组装检索过滤条件：仅可售（审核通过 + 已上架）为基线，再叠加关键词与各筛选维度。
     */
    private BoolQuery.Builder buildFilterQuery(GoodsSearchDTO dto) {
        BoolQuery.Builder bool = new BoolQuery.Builder();
        bool.must(m -> m.term(t -> t.field("authFlag").value("PASS")));
        bool.must(m -> m.term(t -> t.field("marketEnable").value("UPPER")));

        if (CharSequenceUtil.isNotBlank(dto.getKeyword())) {
            bool.must(m -> m.multiMatch(mm -> mm
                    .fields("goodsName^3", "sellingPoint^2", "storeName", "brandName")
                    .query(dto.getKeyword())
                    .analyzer("ik_smart_analyzer")));
        }
        if (CharSequenceUtil.isNotBlank(dto.getCategoryId())) {
            bool.filter(f -> f.term(t -> t.field("categoryPathIds").value(dto.getCategoryId())));
        }
        if (CharSequenceUtil.isNotBlank(dto.getBrandId())) {
            bool.filter(f -> f.term(t -> t.field("brandId").value(dto.getBrandId())));
        }
        if (CharSequenceUtil.isNotBlank(dto.getStoreId())) {
            bool.filter(f -> f.term(t -> t.field("storeId").value(dto.getStoreId())));
        }
        if (CharSequenceUtil.isNotBlank(dto.getStoreCatId())) {
            bool.filter(f -> f.term(t -> t.field("storeCategoryPathIds").value(dto.getStoreCatId())));
        }
        if (Boolean.TRUE.equals(dto.getRecommend())) {
            bool.filter(f -> f.term(t -> t.field("recommend").value(true)));
        }
        if (CharSequenceUtil.isNotBlank(dto.getGoodsType())) {
            bool.filter(f -> f.term(t -> t.field("goodsType").value(dto.getGoodsType())));
        }
        if (CharSequenceUtil.isNotBlank(dto.getSalesModel())) {
            bool.filter(f -> f.term(t -> t.field("salesModel").value(dto.getSalesModel())));
        }
        if (CharSequenceUtil.isNotBlank(dto.getIds())) {
            List<FieldValue> ids = Arrays.stream(dto.getIds().split(","))
                    .map(String::trim)
                    .filter(CharSequenceUtil::isNotBlank)
                    .map(FieldValue::of)
                    .toList();
            if (!ids.isEmpty()) {
                bool.filter(f -> f.terms(t -> t.field("_id").terms(v -> v.value(ids))));
            }
        }
        applyPriceFilter(bool, dto.getPrice());
        return bool;
    }

    /**
     * 解析价格区间字符串（min_max，允许单边为空）。
     */
    private void applyPriceFilter(BoolQuery.Builder bool, String price) {
        if (CharSequenceUtil.isBlank(price)) {
            return;
        }
        String[] parts = price.split("_");
        Double min = null;
        Double max = null;
        try {
            if (parts.length >= 1 && CharSequenceUtil.isNotBlank(parts[0])) {
                min = Double.parseDouble(parts[0].trim());
            }
            if (parts.length >= 2 && CharSequenceUtil.isNotBlank(parts[1])) {
                max = Double.parseDouble(parts[1].trim());
            }
        } catch (NumberFormatException e) {
            log.warn("[ES] 价格区间解析失败, price={}", price);
            return;
        }
        Double fMin = min;
        Double fMax = max;
        bool.filter(f -> f.range(r -> r.number(n -> {
            var b = n.field("price");
            if (fMin != null) {
                b.gte(fMin);
            }
            if (fMax != null) {
                b.lte(fMax);
            }
            return b;
        })));
    }

    /**
     * 排序映射：白名单字段映射到 ES 字段，未知字段回退默认（销量倒序 + 上架时间倒序）。
     */
    private void applySort(SearchRequest.Builder req, PageVO pageVo, boolean hasKeyword) {
        SortOrder order = "asc".equalsIgnoreCase(pageVo.getOrder()) ? SortOrder.Asc : SortOrder.Desc;
        String sort = pageVo.getSort();
        if (CharSequenceUtil.isBlank(sort)) {
            if (hasKeyword) {
                req.sort(s -> s.score(sc -> sc.order(SortOrder.Desc)));
            }
            req.sort(s -> s.field(f -> f.field("buyCount").order(SortOrder.Desc)));
            req.sort(s -> s.field(f -> f.field("releaseTime").order(SortOrder.Desc)));
            return;
        }
        String esField = switch (sort) {
            case "price" -> "price";
            case "buy_count", "buyCount" -> "buyCount";
            case "grade" -> "grade";
            case "create_time", "createTime" -> "releaseTime";
            default -> null;
        };
        if (esField == null) {
            req.sort(s -> s.field(f -> f.field("buyCount").order(SortOrder.Desc)));
            return;
        }
        req.sort(s -> s.field(f -> f.field(esField).order(order)));
    }
}
