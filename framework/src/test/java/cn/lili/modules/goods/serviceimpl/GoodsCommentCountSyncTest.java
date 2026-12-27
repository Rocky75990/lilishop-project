package cn.lili.modules.goods.serviceimpl;

import cn.lili.cache.Cache;
import cn.lili.cache.CachePrefix;
import cn.lili.modules.goods.entity.dos.Goods;
import cn.lili.modules.goods.entity.dos.GoodsSku;
import cn.lili.modules.goods.entity.vos.GoodsVO;
import cn.lili.modules.goods.mapper.GoodsMapper;
import cn.lili.modules.goods.mapper.GoodsSkuMapper;
import cn.lili.modules.goods.service.GoodsSkuService;
import cn.lili.modules.member.mapper.MemberEvaluationMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 商品评价汇总统计与SKU缓存失效单元测试。
 * 验证评价完成后同步更新商品/SKU评价数并精准失效SKU详情缓存（不误删库存缓存），
 * 确保买家端商品详情页「累计评价」实时刷新。
 *
 * @author Bulbasaur
 * @since 2026-12-22
 */
@ExtendWith(MockitoExtension.class)
class GoodsCommentCountSyncTest {

    /** 商品SKU数据访问模拟 */
    @Mock
    private GoodsSkuMapper goodsSkuMapper;

    /** 商品缓存模拟 */
    @Mock
    private Cache<Object> skuCache;

    /** 被测SKU服务实现 */
    @InjectMocks
    private GoodsSkuServiceImpl goodsSkuService;

    /** 商品数据访问模拟 */
    @Mock
    private GoodsMapper goodsMapper;

    /** 会员评价数据访问模拟 */
    @Mock
    private MemberEvaluationMapper memberEvaluationMapper;

    /** 商品SKU服务模拟（用于商品服务联动验证） */
    @Mock
    private GoodsSkuService mockGoodsSkuService;

    /** 商品视图缓存模拟 */
    @Mock
    private Cache<GoodsVO> goodsCache;

    /** 被测商品服务实现 */
    @InjectMocks
    private GoodsServiceImpl goodsService;

    /**
     * 初始化 MyBatis-Plus 实体元信息缓存，支持纯单测环境执行 LambdaUpdateWrapper。
     */
    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, GoodsSku.class);
        TableInfoHelper.initTableInfo(assistant, Goods.class);
    }

    @Test
    @DisplayName("更新SKU好评率与评价数后应清理该商品下全部SKU详情缓存且保留库存缓存")
    void updateGoodsSkuGradeEvictsSkuDetailCacheWithoutClearingStock() {
        String goodsId = "G-1001";
        when(goodsSkuMapper.getGoodsSkuIdByGoodsId(goodsId)).thenReturn(List.of("SKU-1", "SKU-2"));

        goodsSkuService.updateGoodsSkuGrade(goodsId, 95.0, 3);

        verify(goodsSkuMapper).update(isNull(), any(Wrapper.class));
        verify(skuCache).remove(GoodsSkuService.getCacheKeys("SKU-1"));
        verify(skuCache).remove(GoodsSkuService.getCacheKeys("SKU-2"));
        verify(skuCache, never()).remove(GoodsSkuService.getStockCacheKey("SKU-1"));
        verify(skuCache, never()).remove(GoodsSkuService.getStockCacheKey("SKU-2"));
    }

    @Test
    @DisplayName("评价完成后更新商品与SKU评价数并清理SPU缓存")
    void updateGoodsCommentNumUpdatesGoodsAndTriggersSkuGradeCacheEviction() {
        String goodsId = "G-2001";
        String skuId = "SKU-2001";
        GoodsSku cachedSku = new GoodsSku();
        cachedSku.setId(skuId);
        cachedSku.setGoodsId(goodsId);

        Goods goods = new Goods();
        goods.setId(goodsId);
        goods.setCommentNum(0);

        when(mockGoodsSkuService.getGoodsSkuByIdFromCache(skuId)).thenReturn(cachedSku);
        when(goodsMapper.selectById(goodsId)).thenReturn(goods);
        when(memberEvaluationMapper.selectCount(any(Wrapper.class))).thenReturn(2L, 1L);

        goodsService.updateGoodsCommentNum(goodsId, skuId);

        assertEquals(2, goods.getCommentNum());
        assertEquals(50.0, goods.getGrade());
        verify(goodsMapper).updateById(goods);
        verify(mockGoodsSkuService).updateGoodsSkuGrade(goodsId, 50.0, 2);
        verify(goodsCache).remove(CachePrefix.GOODS.getPrefix() + goodsId);
    }
}
