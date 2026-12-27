package cn.lili.security;

import cn.lili.common.utils.SpelUtil;
import cn.lili.controller.manager.goods.GoodsManagerController;
import cn.lili.controller.manager.order.AfterSaleManagerController;
import cn.lili.controller.manager.order.OrderComplaintManagerController;
import cn.lili.controller.manager.order.OrderManagerController;
import cn.lili.controller.manager.passport.AdminUserManagerController;
import cn.lili.controller.manager.passport.MemberManagerController;
import cn.lili.controller.manager.permission.DepartmentManagerController;
import cn.lili.controller.manager.permission.DepartmentRoleManagerController;
import cn.lili.controller.manager.permission.MenuManagerController;
import cn.lili.controller.manager.permission.RoleManagerController;
import cn.lili.controller.manager.permission.RoleMenuManagerController;
import cn.lili.controller.manager.permission.StoreMenuManagerController;
import cn.lili.controller.manager.permission.UserRoleManagerController;
import cn.lili.controller.manager.setting.LogManagerController;
import cn.lili.controller.manager.setting.MessageQueueManagerController;
import cn.lili.controller.manager.setting.MessageTemplateManagerController;
import cn.lili.controller.manager.setting.SettingManagerController;
import cn.lili.controller.manager.setting.TimedTaskManagerController;
import cn.lili.controller.manager.setting.WebhookManagerController;
import cn.lili.controller.manager.store.BillManagerController;
import cn.lili.controller.manager.store.StoreManagerController;
import cn.lili.controller.manager.wallet.MemberWalletManagerController;
import cn.lili.controller.manager.wallet.MemberWithdrawApplyManagerController;
import cn.lili.modules.system.aspect.annotation.SystemLogPoint;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 管理端 {@link SystemLogPoint} 操作审计契约与 SpEL 表达式安全回归测试。
 * <p>
 * 扫描全部管理端控制器中标注了 {@link SystemLogPoint} 的接口，校验：
 * <ul>
 *     <li>审计标题非空且 {@code customerLog} 不泄露明文密码或密钥变量；</li>
 *     <li>所有 {@code customerLog} SpEL 表达式在实参正常传入与全 {@code null} 场景下均可安全求值，杜绝参数名拼错或空指针；</li>
 *     <li>权限/账号、资金/财务、系统配置/任务调度、店铺/商品/投诉风控四类高危写接口保持审计覆盖。</li>
 * </ul>
 *
 * @author Bulbasaur
 * @since 2026-12-18
 */
class SystemLogPointContractTest {

    /** 禁止在审计日志 SpEL 中引用的敏感变量名 */
    private static final Set<String> FORBIDDEN_SPEL_TOKENS = Set.of("#password", "#newpassword", "#secret");

    /**
     * 扫描全部管理端控制器，验证每处 @SystemLogPoint 的标题、敏感字段防泄露及 SpEL 求值安全性。
     *
     * @throws Exception 反射扫描类失败时抛出
     */
    @Test
    @DisplayName("全量管理端 @SystemLogPoint 的 SpEL 表达式合法、空值安全且不记录敏感凭证")
    void allManagerSystemLogPointsEvaluateSafely() throws Exception {
        List<Class<?>> controllers = scanManagerControllers();
        assertFalse(controllers.isEmpty(), "应至少扫描到一个管理端 RestController");

        int checkedMethods = 0;
        List<String> failures = new ArrayList<>();

        for (Class<?> controller : controllers) {
            for (Method method : controller.getDeclaredMethods()) {
                SystemLogPoint point = method.getAnnotation(SystemLogPoint.class);
                if (point == null) {
                    continue;
                }
                checkedMethods++;
                String location = controller.getSimpleName() + "#" + method.getName();

                if (point.description().isBlank()) {
                    failures.add(location + ": description 不能为空");
                }

                String expr = point.customerLog();
                if (expr.isBlank()) {
                    continue;
                }

                String lowered = expr.toLowerCase(Locale.ROOT);
                for (String forbidden : FORBIDDEN_SPEL_TOKENS) {
                    if (lowered.contains(forbidden)) {
                        failures.add(location + ": customerLog 不应引用敏感变量 " + forbidden);
                    }
                }

                // 1) 正常示例参数求值
                try {
                    Object[] sampleArgs = buildSampleArgs(method);
                    String rendered = SpelUtil.compileParams(mockJoinPoint(method, sampleArgs), "ok", expr);
                    assertNotNull(rendered, location + " 求值结果不应为 null");
                } catch (Exception e) {
                    failures.add(location + " (sample args) SpEL 求值失败: " + e.getMessage());
                }

                // 2) 全 null 参数求值，防止 DTO 为空时抛出 SpelEvaluationException
                try {
                    Object[] nullArgs = new Object[method.getParameterCount()];
                    String rendered = SpelUtil.compileParams(mockJoinPoint(method, nullArgs), "ok", expr);
                    assertNotNull(rendered, location + " 空参数求值结果不应为 null");
                } catch (Exception e) {
                    failures.add(location + " (null args) SpEL 空值不安全: " + e.getMessage());
                }
            }
        }

        assertTrue(checkedMethods >= 60, "管理端应至少覆盖 60 处 @SystemLogPoint，实际仅 " + checkedMethods);
        if (!failures.isEmpty()) {
            fail("发现不合法的 @SystemLogPoint 配置:\n - " + String.join("\n - ", failures));
        }
    }

    /**
     * 校验四类核心高危写接口控制器均已纳入 @SystemLogPoint 审计覆盖，防止重构误删。
     */
    @Test
    @DisplayName("权限、资金、系统配置与风控四类高危写接口保持 @SystemLogPoint 覆盖")
    void highRiskWriteEndpointsMustBeAudited() {
        assertHasSystemLogPoint(AdminUserManagerController.class, "edit");
        assertHasSystemLogPoint(AdminUserManagerController.class, "editPassword");
        assertHasSystemLogPoint(AdminUserManagerController.class, "resetPassword");
        assertHasSystemLogPoint(AdminUserManagerController.class, "register");
        assertHasSystemLogPoint(AdminUserManagerController.class, "disable");
        assertHasSystemLogPoint(AdminUserManagerController.class, "delAllByIds");

        assertHasSystemLogPoint(RoleManagerController.class, "add", cn.lili.modules.permission.entity.dos.Role.class);
        assertHasSystemLogPoint(RoleManagerController.class, "edit");
        assertHasSystemLogPoint(RoleManagerController.class, "delByIds");
        assertHasSystemLogPoint(RoleMenuManagerController.class, "save");
        assertHasSystemLogPoint(MenuManagerController.class, "add");
        assertHasSystemLogPoint(MenuManagerController.class, "edit");
        assertHasSystemLogPoint(MenuManagerController.class, "delByIds");
        assertHasSystemLogPoint(StoreMenuManagerController.class, "add");
        assertHasSystemLogPoint(StoreMenuManagerController.class, "edit");
        assertHasSystemLogPoint(StoreMenuManagerController.class, "delByIds");
        assertHasSystemLogPoint(UserRoleManagerController.class, "update");
        assertHasSystemLogPoint(DepartmentManagerController.class, "save");
        assertHasSystemLogPoint(DepartmentManagerController.class, "update");
        assertHasSystemLogPoint(DepartmentManagerController.class, "delAllByIds");
        assertHasSystemLogPoint(DepartmentRoleManagerController.class, "update");

        assertHasSystemLogPoint(MemberWithdrawApplyManagerController.class, "audit");
        assertHasSystemLogPoint(MemberWalletManagerController.class, "increase");
        assertHasSystemLogPoint(MemberManagerController.class, "updateMemberPoint");
        assertHasSystemLogPoint(AfterSaleManagerController.class, "refund");
        assertHasSystemLogPoint(AfterSaleManagerController.class, "review");
        assertHasSystemLogPoint(BillManagerController.class, "pay");
        assertHasSystemLogPoint(OrderManagerController.class, "payOrder");
        assertHasSystemLogPoint(OrderManagerController.class, "consignee");
        assertHasSystemLogPoint(OrderManagerController.class, "cancel");

        assertHasSystemLogPoint(SettingManagerController.class, "saveConfig");
        assertHasSystemLogPoint(TimedTaskManagerController.class, "update");
        assertHasSystemLogPoint(TimedTaskManagerController.class, "trigger");
        assertHasSystemLogPoint(LogManagerController.class, "delByIds");
        assertHasSystemLogPoint(LogManagerController.class, "delAll");
        assertHasSystemLogPoint(MessageTemplateManagerController.class, "updateSwitch");
        assertHasSystemLogPoint(MessageTemplateManagerController.class, "updateNotice");
        assertHasSystemLogPoint(MessageTemplateManagerController.class, "updateSms");
        assertHasSystemLogPoint(MessageTemplateManagerController.class, "updateWechatOa");
        assertHasSystemLogPoint(MessageTemplateManagerController.class, "updateWechatMp");
        assertHasSystemLogPoint(WebhookManagerController.class, "createEndpoint");
        assertHasSystemLogPoint(MessageQueueManagerController.class, "clearAllDeadLetters");

        assertHasSystemLogPoint(StoreManagerController.class, "add");
        assertHasSystemLogPoint(StoreManagerController.class, "edit");
        assertHasSystemLogPoint(StoreManagerController.class, "audit");
        assertHasSystemLogPoint(StoreManagerController.class, "disable");
        assertHasSystemLogPoint(StoreManagerController.class, "enable");
        assertHasSystemLogPoint(GoodsManagerController.class, "restock");
        assertHasSystemLogPoint(GoodsManagerController.class, "auth");
        assertHasSystemLogPoint(GoodsManagerController.class, "unpGoods");
        assertHasSystemLogPoint(GoodsManagerController.class, "underGoods");
        assertHasSystemLogPoint(GoodsManagerController.class, "updateVirtualSales");
        assertHasSystemLogPoint(GoodsManagerController.class, "batchUpdateVirtualSales");
        assertHasSystemLogPoint(OrderComplaintManagerController.class, "updateStatus");
        assertHasSystemLogPoint(OrderComplaintManagerController.class, "complete");
    }

    /**
     * 扫描管理端包路径下全部 {@link RestController} 类。
     *
     * @return 控制器类列表
     * @throws ClassNotFoundException 类加载失败时抛出
     */
    private List<Class<?>> scanManagerControllers() throws ClassNotFoundException {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        List<Class<?>> controllers = new ArrayList<>();
        for (BeanDefinition candidate : scanner.findCandidateComponents("cn.lili.controller.manager")) {
            if (candidate.getBeanClassName() != null) {
                controllers.add(Class.forName(candidate.getBeanClassName()));
            }
        }
        return controllers;
    }

    /**
     * 断言指定控制器的目标方法上存在 {@link SystemLogPoint} 注解。
     *
     * @param controller 控制器类
     * @param methodName 方法名
     * @param paramTypes 可选参数类型（存在重载时用于精确匹配）
     */
    private void assertHasSystemLogPoint(Class<?> controller, String methodName, Class<?>... paramTypes) {
        Method matched = null;
        for (Method method : controller.getDeclaredMethods()) {
            if (!method.getName().equals(methodName)) {
                continue;
            }
            if (paramTypes.length == 0 || java.util.Arrays.equals(method.getParameterTypes(), paramTypes)) {
                matched = method;
                break;
            }
        }
        assertNotNull(matched, "未找到方法 " + controller.getSimpleName() + "#" + methodName);
        assertNotNull(matched.getAnnotation(SystemLogPoint.class),
                "高危写接口缺少 @SystemLogPoint: " + controller.getSimpleName() + "#" + methodName);
    }

    /**
     * 构造与目标方法参数签名匹配的模拟 {@link JoinPoint}。
     *
     * @param method 目标方法
     * @param args   调用实参
     * @return 模拟切点
     */
    private JoinPoint mockJoinPoint(Method method, Object[] args) {
        JoinPoint jp = mock(JoinPoint.class);
        MethodSignature signature = mock(MethodSignature.class);
        when(jp.getSignature()).thenReturn(signature);
        when(signature.getMethod()).thenReturn(method);
        when(jp.getArgs()).thenReturn(args);
        return jp;
    }

    /**
     * 按方法参数类型构造非空示例实参，用于验证 SpEL 表达式可正常解析属性与集合方法。
     *
     * @param method 目标方法
     * @return 示例实参数组
     */
    private Object[] buildSampleArgs(Method method) {
        Class<?>[] types = method.getParameterTypes();
        Object[] args = new Object[types.length];
        for (int i = 0; i < types.length; i++) {
            args[i] = createSampleValue(types[i]);
        }
        return args;
    }

    /**
     * 为常见基础类型、集合及无参构造 DTO 创建非空测试实例。
     *
     * @param type 目标类型
     * @return 示例对象
     */
    private Object createSampleValue(Class<?> type) {
        if (type == String.class) {
            return "sample";
        }
        if (type == Integer.class || type == int.class) {
            return 1;
        }
        if (type == Long.class || type == long.class) {
            return 1L;
        }
        if (type == Boolean.class || type == boolean.class) {
            return Boolean.TRUE;
        }
        if (type == BigDecimal.class) {
            return BigDecimal.TEN;
        }
        if (List.class.isAssignableFrom(type)) {
            return List.of("id-1");
        }
        if (Set.class.isAssignableFrom(type)) {
            return Collections.singleton("id-1");
        }
        if (type.isEnum()) {
            Object[] constants = type.getEnumConstants();
            return constants != null && constants.length > 0 ? constants[0] : null;
        }
        try {
            Constructor<?> ctor = type.getDeclaredConstructor();
            ctor.setAccessible(true);
            return ctor.newInstance();
        } catch (Exception ignored) {
            return null;
        }
    }
}
