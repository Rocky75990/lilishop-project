package cn.lili.modules.goods.serviceimpl;

import cn.lili.cache.Cache;
import cn.lili.common.enums.ResultCode;
import cn.lili.common.exception.ServiceException;
import cn.lili.common.security.AuthUser;
import cn.lili.common.security.context.UserContext;
import cn.lili.common.security.enums.UserEnums;
import cn.lili.modules.goods.entity.dos.Goods;
import cn.lili.modules.goods.entity.dos.GoodsGallery;
import cn.lili.modules.goods.entity.dos.GoodsSku;
import cn.lili.modules.goods.entity.dto.GoodsOperationDTO;
import cn.lili.modules.goods.entity.enums.GoodsSalesModeEnum;
import cn.lili.modules.goods.entity.enums.GoodsTypeEnum;
import cn.lili.modules.goods.entity.vos.GoodsVO;
import cn.lili.modules.goods.mapper.GoodsMapper;
import cn.lili.modules.goods.service.CategoryService;
import cn.lili.modules.goods.service.GoodsGalleryService;
import cn.lili.modules.goods.service.GoodsSearchParamService;
import cn.lili.modules.goods.service.GoodsSkuService;
import cn.lili.modules.goods.support.GoodsMarketAuditManager;
import cn.lili.modules.goods.support.GoodsSkuReadSupport;
import cn.lili.modules.goods.support.GoodsSkuStatusSupport;
import cn.lili.modules.goods.support.GoodsStoreMarketSupport;
import cn.lili.modules.goods.support.GoodsVOAssembler;
import cn.lili.modules.store.entity.vos.StoreVO;
import cn.lili.modules.store.service.StoreService;
import cn.lili.modules.system.entity.dos.Setting;
import cn.lili.modules.system.entity.dto.GoodsSetting;
import cn.lili.modules.system.entity.enums.SettingEnum;
import cn.lili.modules.system.service.SettingService;
import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 商品发布与编辑主图必填及地址格式校验单元测试：
 * 防止外部直调发品/编辑接口绕过前端校验写入无图或非法占位图商品。
 *
 * @author Bulbasaur
 * @since 2026-12-22
 */
@DisplayName("商品发布与编辑主图校验测试")
class GoodsGalleryValidationTest {

    private static final String STORE_ID = "store-1";
    private static final String GOODS_ID = "goods-1";

    private GoodsServiceImpl goodsService;
    private GoodsMapper goodsMapper;
    private GoodsSkuService goodsSkuService;
    private GoodsGalleryService goodsGalleryService;
    private Cache<GoodsVO> cache;

    /**
     * 初始化商品实体 MyBatis-Plus 表元数据。
     */
    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, Goods.class);
    }

    /**
     * 构造每个用例独立的商品服务实例及模拟依赖。
     */
    @BeforeEach
    void setUp() {
        goodsMapper = mock(GoodsMapper.class);
        when(goodsMapper.update(org.mockito.ArgumentMatchers.<Goods>isNull(), any(Wrapper.class))).thenReturn(1);
        when(goodsMapper.updateById(any(Goods.class))).thenReturn(1);
        doAnswer(invocation -> {
            Goods goods = invocation.getArgument(0);
            if (goods.getId() == null) {
                goods.setId(GOODS_ID);
            }
            return 1;
        }).when(goodsMapper).insert(any(Goods.class));
        when(goodsMapper.selectById(GOODS_ID)).thenReturn(existingGoods());

        goodsSkuService = mock(GoodsSkuService.class);
        goodsGalleryService = mock(GoodsGalleryService.class);
        SettingService settingService = mock(SettingService.class);
        StoreService storeService = mock(StoreService.class);
        cache = mock(Cache.class);

        GoodsSetting goodsSetting = new GoodsSetting();
        goodsSetting.setGoodsCheck(false);
        Setting setting = new Setting();
        setting.setSettingValue(JSON.toJSONString(goodsSetting));
        when(settingService.get(SettingEnum.GOODS_SETTING.name())).thenReturn(setting);
        when(storeService.getStoreDetail()).thenReturn(storeDetail());

        when(goodsGalleryService.getGoodsGallery(anyString())).thenAnswer(invocation -> {
            String origin = invocation.getArgument(0);
            GoodsGallery gallery = new GoodsGallery();
            gallery.setOriginal(origin);
            gallery.setSmall(origin);
            gallery.setThumbnail(origin);
            return gallery;
        });

        doNothing().when(goodsSkuService).add(any(Goods.class), any(GoodsOperationDTO.class));
        doNothing().when(goodsSkuService).update(any(Goods.class), any(GoodsOperationDTO.class));
        doNothing().when(goodsGalleryService).add(anyList(), anyString());

        GoodsStoreMarketSupport storeMarkets = new GoodsStoreMarketSupport(goodsMapper, mock(GoodsSkuStatusSupport.class));
        GoodsVOAssembler voAssembler = new GoodsVOAssembler(
                goodsMapper, goodsGalleryService, mock(GoodsSkuReadSupport.class),
                mock(CategoryService.class), null, (Cache) cache);
        GoodsMarketAuditManager auditManager = new GoodsMarketAuditManager(
                goodsMapper, storeMarkets, goodsSkuService, (Cache) cache, null, null, null, null);

        goodsService = spy(new GoodsServiceImpl(
                goodsMapper, settingService, goodsGalleryService, goodsSkuService,
                storeService, null, null, null, null, (Cache) cache,
                mock(GoodsSearchParamService.class), voAssembler, null, null, storeMarkets, auditManager));
    }

    /**
     * 验证新建商品时缺少主图或包含空白/非法地址会被拦截，且不落库商品、SKU 或相册。
     *
     * @param invalidGallery 非法主图列表入参
     */
    @ParameterizedTest
    @MethodSource("invalidGalleryLists")
    @DisplayName("新建商品主图为空或非法时拒绝落库")
    void addGoodsRejectsMissingOrInvalidGallery(List<String> invalidGallery) {
        GoodsOperationDTO dto = validDto(invalidGallery);

        try (MockedStatic<UserContext> context = mockStatic(UserContext.class)) {
            context.when(UserContext::getCurrentUser).thenReturn(storeUser());

            ServiceException ex = assertThrows(ServiceException.class, () -> goodsService.addGoods(dto));
            assertThat(ex.getResultCode()).isEqualTo(ResultCode.GOODS_GALLERY_EMPTY);
        }

        verify(goodsMapper, never()).insert(any(Goods.class));
        verify(goodsSkuService, never()).add(any(Goods.class), any(GoodsOperationDTO.class));
        verify(goodsGalleryService, never()).add(anyList(), anyString());
    }

    /**
     * 验证编辑商品时清空主图或传入非法占位地址会被拦截，且不更新商品表与缓存。
     *
     * @param invalidGallery 非法主图列表入参
     */
    @ParameterizedTest
    @MethodSource("invalidGalleryLists")
    @DisplayName("编辑商品主图为空或非法时拒绝更新")
    void editGoodsRejectsMissingOrInvalidGallery(List<String> invalidGallery) {
        GoodsOperationDTO dto = validDto(invalidGallery);

        try (MockedStatic<UserContext> context = mockStatic(UserContext.class)) {
            context.when(UserContext::getCurrentUser).thenReturn(storeUser());

            ServiceException ex = assertThrows(ServiceException.class, () -> goodsService.editGoods(dto, GOODS_ID));
            assertThat(ex.getResultCode()).isEqualTo(ResultCode.GOODS_GALLERY_EMPTY);
        }

        verify(goodsMapper, never()).updateById(any(Goods.class));
        verify(goodsSkuService, never()).update(any(Goods.class), any(GoodsOperationDTO.class));
        verify(goodsGalleryService, never()).add(anyList(), anyString());
        verify(cache, never()).remove(any());
    }

    /**
     * 验证新建商品支持 http(s):// 与本地存储 /files/... 图片路径，并自动去除首尾空白。
     *
     * @param rawImage 含外层空白的合法主图地址
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "  https://lilishop-oss.oss-cn-beijing.aliyuncs.com/demo.jpg  ",
            "http://cdn.example.com/a.png",
            " /files/goods/main.png "
    })
    @DisplayName("新建商品兼容合法网络图与本地相对路径并去空白")
    void addGoodsAcceptsValidGalleryUrlsAndTrimsWhitespace(String rawImage) {
        String expected = rawImage.trim();
        GoodsOperationDTO dto = validDto(List.of(rawImage));

        try (MockedStatic<UserContext> context = mockStatic(UserContext.class)) {
            context.when(UserContext::getCurrentUser).thenReturn(storeUser());
            goodsService.addGoods(dto);
        }

        ArgumentCaptor<Goods> goodsCaptor = ArgumentCaptor.forClass(Goods.class);
        verify(goodsMapper).insert(goodsCaptor.capture());
        assertThat(goodsCaptor.getValue().getOriginal()).isEqualTo(expected);
        assertThat(goodsCaptor.getValue().getThumbnail()).isEqualTo(expected);
        assertThat(goodsCaptor.getValue().getSmall()).isEqualTo(expected);
        verify(goodsGalleryService).add(eq(List.of(expected)), eq(GOODS_ID));
    }

    /**
     * 验证 GoodsOperationDTO 的 Bean Validation 注解可直接在控制器 @Valid 入口拦截空相册与空白元素。
     */
    @Test
    @DisplayName("GoodsOperationDTO 参数校验注解拦截空相册与空白图片项")
    void dtoBeanValidationRejectsEmptyOrBlankGallery() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();

            GoodsOperationDTO nullGallery = validDto(null);
            Set<ConstraintViolation<GoodsOperationDTO>> nullViolations = validator.validate(nullGallery);
            assertThat(nullViolations)
                    .anySatisfy(v -> assertThat(v.getPropertyPath().toString()).isEqualTo("goodsGalleryList"));

            GoodsOperationDTO emptyGallery = validDto(Collections.emptyList());
            Set<ConstraintViolation<GoodsOperationDTO>> emptyViolations = validator.validate(emptyGallery);
            assertThat(emptyViolations)
                    .anySatisfy(v -> assertThat(v.getPropertyPath().toString()).isEqualTo("goodsGalleryList"));

            GoodsOperationDTO blankItemGallery = validDto(List.of("   "));
            Set<ConstraintViolation<GoodsOperationDTO>> blankViolations = validator.validate(blankItemGallery);
            assertThat(blankViolations)
                    .anySatisfy(v -> assertThat(v.getPropertyPath().toString()).startsWith("goodsGalleryList"));
        }
    }

    /**
     * 验证 SKU 规格图片为空白字符串时回退使用商品主图，避免 SKU 写入空白图片地址。
     */
    @Test
    @DisplayName("SKU规格图为空白时回退至商品主图")
    void skuRenderImagesFallsBackToGoodsMainImageWhenSpecImageBlank() {
        GoodsSkuServiceImpl skuService = new GoodsSkuServiceImpl(
                null, null, null, goodsGalleryService, null, null, null, null, null, null, null, null, null, null, null);

        GoodsSku sku = new GoodsSku();
        sku.setSpecs("{\"images\":[\"   \"]}");

        skuService.renderImages(sku, List.of("https://img.example/main.png"));

        assertThat(sku.getOriginal()).isEqualTo("https://img.example/main.png");
        assertThat(sku.getThumbnail()).isEqualTo("https://img.example/main.png");
        assertThat(sku.getSmall()).isEqualTo("https://img.example/main.png");
    }

    /**
     * 提供各类无图、空白项与非法占位地址测试用例。
     *
     * @return 非法主图列表流
     */
    private static Stream<List<String>> invalidGalleryLists() {
        return Stream.of(
                null,
                Collections.emptyList(),
                List.of(""),
                List.of("   "),
                List.of("null"),
                List.of("undefined"),
                List.of("javascript:alert(1)"),
                List.of("https://"),
                List.of("/"),
                List.of("//"),
                List.of("https://img.example/ok.png", "   ")
        );
    }

    /**
     * 构造包含必填业务字段的商品操作参数对象。
     *
     * @param galleryList 待测试的商品主图列表
     * @return 商品操作参数
     */
    private GoodsOperationDTO validDto(List<String> galleryList) {
        GoodsOperationDTO dto = new GoodsOperationDTO();
        dto.setGoodsName("测试商品");
        dto.setPrice(new BigDecimal("99.00"));
        dto.setSalesModel(GoodsSalesModeEnum.RETAIL.name());
        dto.setGoodsType(GoodsTypeEnum.PHYSICAL_GOODS.name());
        dto.setTemplateId("tpl-1");
        dto.setGoodsUnit("件");
        dto.setRelease(true);
        dto.setRecommend(false);
        dto.setGoodsGalleryList(galleryList);

        Map<String, Object> sku = new HashMap<>();
        sku.put("sn", "SN-1");
        sku.put("price", "99.00");
        sku.put("cost", "50.00");
        sku.put("weight", "1");
        sku.put("quantity", "10");
        dto.setSkuList(List.of(sku));
        return dto;
    }

    /**
     * 构造当前登录商家身份。
     *
     * @return 商家登录上下文对象
     */
    private AuthUser storeUser() {
        return AuthUser.builder()
                .id("user-1")
                .storeId(STORE_ID)
                .role(UserEnums.STORE)
                .username("13011111111")
                .build();
    }

    /**
     * 构造当前商家店铺基础信息。
     *
     * @return 店铺视图对象
     */
    private StoreVO storeDetail() {
        StoreVO store = new StoreVO();
        store.setId(STORE_ID);
        store.setStoreName("家家乐");
        store.setSelfOperated(false);
        return store;
    }

    /**
     * 构造已存在的商品记录，用于编辑场景归属校验。
     *
     * @return 已存在商品实体
     */
    private Goods existingGoods() {
        Goods goods = new Goods();
        goods.setId(GOODS_ID);
        goods.setStoreId(STORE_ID);
        goods.setStoreName("家家乐");
        goods.setGoodsName("原测试商品");
        goods.setGoodsType(GoodsTypeEnum.PHYSICAL_GOODS.name());
        goods.setTemplateId("tpl-1");
        return goods;
    }
}
