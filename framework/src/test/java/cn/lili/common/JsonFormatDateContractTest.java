package cn.lili.common;

import cn.lili.modules.appointment.entity.dos.AppointmentOrderExt;
import cn.lili.modules.appointment.entity.vo.AppointmentSlotStockVO;
import cn.lili.modules.goods.entity.dto.GoodsSkuDTO;
import cn.lili.modules.goods.entity.dto.RebuildStatus;
import cn.lili.modules.goods.entity.vos.GoodsArrivalRecordVO;
import cn.lili.modules.goods.entity.vos.GoodsArrivalSummaryVO;
import cn.lili.modules.member.entity.dos.PaidMemberOrder;
import cn.lili.modules.order.aftersale.entity.dos.AfterSale;
import cn.lili.modules.order.order.entity.dos.OrderPackage;
import cn.lili.modules.payment.kit.params.dto.CashierParam;
import cn.lili.modules.promotion.entity.dos.LotteryRecord;
import cn.lili.modules.statistics.entity.dos.PlatformViewData;
import cn.lili.modules.store.entity.dto.StoreSettlementDay;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.RegexPatternTypeFilter;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 后端响应实体与 VO 时间字段 JSON 序列化契约测试。
 *
 * <p>校验业务模块下所有响应实体（DO/VO/关键响应 DTO）的时间字段均显式标注
 * {@link JsonFormat}（或 {@link JsonIgnore}），避免未配置全局 Jackson 日期格式时
 * 向前端泄漏原始 ISO 字符串或时间戳数组。</p>
 *
 * @author Bulbasaur
 * @since 2026-12-22
 */
class JsonFormatDateContractTest {

    /** 仅用于内部搜索引擎文档而非前端展示的类名白名单 */
    private static final Set<String> NON_HTTP_CLASS_ALLOWLIST = Set.of(
            "cn.lili.modules.search.entity.dos.GoodsIndex"
    );

    /** 需要纳入时间格式契约校验的常见响应 DTO 类 */
    private static final List<Class<?>> RESPONSE_DTO_CLASSES = List.of(
            CashierParam.class,
            RebuildStatus.class,
            GoodsSkuDTO.class,
            StoreSettlementDay.class
    );

    /** 受约束的时间类型集合 */
    private static final Set<Class<?>> TEMPORAL_TYPES = Set.of(
            Date.class,
            Timestamp.class,
            LocalDate.class,
            LocalDateTime.class,
            OffsetDateTime.class,
            ZonedDateTime.class
    );

    /**
     * 扫描 cn.lili.modules 下全部响应 DO/VO 与关键响应 DTO，确认不存在漏加 @JsonFormat 的时间字段。
     */
    @Test
    void allResponseTemporalFieldsMustDeclareJsonFormat() throws ClassNotFoundException {
        ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new RegexPatternTypeFilter(
                Pattern.compile("cn\\.lili\\.modules\\..*\\.entity\\.(dos|vo|vos)\\.[^.]+")));

        List<Class<?>> classesToCheck = new ArrayList<>(RESPONSE_DTO_CLASSES);
        for (BeanDefinition bd : scanner.findCandidateComponents("cn.lili.modules")) {
            String className = bd.getBeanClassName();
            if (className == null || NON_HTTP_CLASS_ALLOWLIST.contains(className)) {
                continue;
            }
            if (isPureQueryParamClass(className) || isLombokBuilderClass(className)) {
                continue;
            }
            classesToCheck.add(Class.forName(className));
        }

        assertFalse(classesToCheck.isEmpty(), "应扫描到业务响应实体与 VO 类");

        List<String> violations = new ArrayList<>();
        for (Class<?> clazz : classesToCheck) {
            for (Field field : clazz.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) {
                    continue;
                }
                if (!TEMPORAL_TYPES.contains(field.getType())) {
                    continue;
                }
                if (field.isAnnotationPresent(JsonIgnore.class)) {
                    continue;
                }
                JsonFormat jsonFormat = field.getAnnotation(JsonFormat.class);
                if (jsonFormat == null || jsonFormat.pattern().isBlank()) {
                    violations.add(clazz.getName() + "#" + field.getName() + " (" + field.getType().getSimpleName() + ")");
                }
            }
        }

        assertTrue(violations.isEmpty(),
                "发现缺少 @JsonFormat 注解的响应时间字段，请补齐时区与格式:\n" + String.join("\n", violations));
    }

    /**
     * 验证代表性修复类在默认 Jackson ObjectMapper 下按预期输出 GMT+8 日期时间或纯日期格式，
     * 不再输出原始 ISO 8601 字符串或数组。
     */
    @Test
    void fixedResponseEntitiesSerializeWithExpectedShanghaiFormats() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());

        // 2026-12-22 21:07:13 Asia/Shanghai
        Instant instant = ZonedDateTime.of(2026, 12, 22, 21, 7, 13, 0, ZoneId.of("Asia/Shanghai")).toInstant();
        Date dateTime = Date.from(instant);

        AfterSale afterSale = new AfterSale();
        afterSale.setRefundTime(dateTime);
        assertEquals("2026-12-22 21:07:13", readFieldText(mapper, afterSale, "refundTime"));

        OrderPackage orderPackage = new OrderPackage();
        orderPackage.setLogisticsTime(dateTime);
        assertEquals("2026-12-22 21:07:13", readFieldText(mapper, orderPackage, "logisticsTime"));

        GoodsArrivalRecordVO arrivalRecord = new GoodsArrivalRecordVO();
        arrivalRecord.setCreateTime(dateTime);
        arrivalRecord.setExpiresAt(dateTime);
        arrivalRecord.setNoticeNextAt(dateTime);
        assertEquals("2026-12-22 21:07:13", readFieldText(mapper, arrivalRecord, "createTime"));
        assertEquals("2026-12-22 21:07:13", readFieldText(mapper, arrivalRecord, "expiresAt"));
        assertEquals("2026-12-22 21:07:13", readFieldText(mapper, arrivalRecord, "noticeNextAt"));

        GoodsArrivalSummaryVO arrivalSummary = new GoodsArrivalSummaryVO();
        arrivalSummary.setLastRegistrationTime(dateTime);
        assertEquals("2026-12-22 21:07:13", readFieldText(mapper, arrivalSummary, "lastRegistrationTime"));

        CashierParam cashierParam = new CashierParam();
        cashierParam.setCreateTime(dateTime);
        assertEquals("2026-12-22 21:07:13", readFieldText(mapper, cashierParam, "createTime"));

        PaidMemberOrder paidMemberOrder = new PaidMemberOrder();
        paidMemberOrder.setPayTime(dateTime);
        paidMemberOrder.setStartTime(dateTime);
        paidMemberOrder.setEndTime(dateTime);
        assertEquals("2026-12-22 21:07:13", readFieldText(mapper, paidMemberOrder, "payTime"));
        assertEquals("2026-12-22 21:07:13", readFieldText(mapper, paidMemberOrder, "startTime"));
        assertEquals("2026-12-22 21:07:13", readFieldText(mapper, paidMemberOrder, "endTime"));

        AppointmentSlotStockVO slotStockVO = new AppointmentSlotStockVO();
        slotStockVO.setSlotDate(dateTime);
        assertEquals("2026-12-22", readFieldText(mapper, slotStockVO, "slotDate"));

        AppointmentOrderExt orderExt = new AppointmentOrderExt();
        orderExt.setSlotDate(dateTime);
        assertEquals("2026-12-22", readFieldText(mapper, orderExt, "slotDate"));

        PlatformViewData viewData = new PlatformViewData();
        viewData.setDate(dateTime);
        assertEquals("2026-12-22", readFieldText(mapper, viewData, "date"));

        StoreSettlementDay settlementDay = new StoreSettlementDay();
        settlementDay.setSettlementDay(dateTime);
        assertEquals("2026-12-22", readFieldText(mapper, settlementDay, "settlementDay"));

        LotteryRecord lotteryRecord = new LotteryRecord();
        lotteryRecord.setDrawDay(LocalDate.of(2026, 12, 22));
        assertEquals("2026-12-22", readFieldText(mapper, lotteryRecord, "drawDay"));
    }

    /**
     * 判断是否为纯入参查询条件类，这类对象仅用于接收前端查询参数而非接口响应输出。
     *
     * @param className 类全限定名
     * @return 是否为纯查询参数类
     */
    private boolean isPureQueryParamClass(String className) {
        return className.endsWith("SearchParams")
                || className.endsWith("QueryParams")
                || className.endsWith("QueryDTO");
    }

    /**
     * 判断是否为 Lombok @Builder 生成的内部构造器类（不参与 JSON 序列化）。
     *
     * @param className 类全限定名
     * @return 是否为 Lombok Builder 内部类
     */
    private boolean isLombokBuilderClass(String className) {
        return className.contains("$") && className.endsWith("Builder");
    }

    /**
     * 将目标对象序列化为 JSON 并读取指定字段文本，校验其不包含原始 ISO 分隔符。
     *
     * @param mapper    Jackson 序列化器
     * @param target    待序列化对象
     * @param fieldName 字段名称
     * @return 序列化后的字段文本
     * @throws Exception 序列化异常
     */
    private String readFieldText(ObjectMapper mapper, Object target, String fieldName) throws Exception {
        String json = mapper.writeValueAsString(target);
        JsonNode node = mapper.readTree(json).get(fieldName);
        assertTrue(node != null && node.isTextual(), fieldName + " 应序列化为字符串，实际 JSON: " + json);
        String text = node.asText();
        assertFalse(text.contains("T"), fieldName + " 不应包含 ISO T 分隔符: " + text);
        return text;
    }
}
