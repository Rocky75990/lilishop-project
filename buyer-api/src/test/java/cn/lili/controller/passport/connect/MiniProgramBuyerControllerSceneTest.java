package cn.lili.controller.passport.connect;

import cn.lili.common.vo.ResultMessage;
import cn.lili.modules.connect.service.ConnectService;
import cn.lili.modules.message.entity.dos.ShortLink;
import cn.lili.modules.message.service.ShortLinkService;
import cn.lili.modules.wechat.service.WechatMPMessageService;
import cn.lili.modules.wechat.util.WechatMpCodeUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 买家端小程序短链场景参数解析接口单元测试。
 *
 * <p>验证入参为空或短链记录不存在（如直接透传 {@code recruit_{distributionId}} 等明文场景值）时
 * 安全返回空数据而不抛出空指针异常导致 HTTP 500。</p>
 *
 * @author Bulbasaur
 * @since 2026-12-24
 */
class MiniProgramBuyerControllerSceneTest {

    /** 短链服务模拟对象 */
    private ShortLinkService shortLinkService;

    /** 被测小程序接口控制器 */
    private MiniProgramBuyerController controller;

    /**
     * 初始化被测控制器与模拟依赖。
     */
    @BeforeEach
    void setUp() {
        shortLinkService = mock(ShortLinkService.class);
        controller = new MiniProgramBuyerController(
                mock(ConnectService.class),
                mock(WechatMpCodeUtil.class),
                mock(WechatMPMessageService.class),
                shortLinkService
        );
    }

    /**
     * 验证空字符串或空白短链 ID 直接返回成功空值，不触发数据库查询。
     */
    @Test
    void getSceneReturnsNullWhenIdBlank() {
        ResultMessage<String> nullRes = controller.getScene(null);
        ResultMessage<String> blankRes = controller.getScene("   ");

        assertTrue(nullRes.isSuccess());
        assertNull(nullRes.getResult());
        assertTrue(blankRes.isSuccess());
        assertNull(blankRes.getResult());
        verify(shortLinkService, never()).getById(org.mockito.ArgumentMatchers.any());
    }

    /**
     * 验证传入非短链表主键的明文场景值（如 recruit_xxx）时安全返回空值而非抛出 NPE。
     */
    @Test
    void getSceneReturnsNullWhenShortLinkMissing() {
        when(shortLinkService.getById("recruit_2135567965399228418")).thenReturn(null);

        ResultMessage<String> res = controller.getScene(" recruit_2135567965399228418 ");

        assertTrue(res.isSuccess());
        assertNull(res.getResult());
        verify(shortLinkService).getById("recruit_2135567965399228418");
    }

    /**
     * 验证命中短链记录时正常返回原始页面参数。
     */
    @Test
    void getSceneReturnsOriginalParamsWhenShortLinkExists() {
        ShortLink shortLink = new ShortLink();
        shortLink.setId("sl_1001");
        shortLink.setOriginalParams("bind,2135567965399228418");
        when(shortLinkService.getById("sl_1001")).thenReturn(shortLink);

        ResultMessage<String> res = controller.getScene("sl_1001");

        assertTrue(res.isSuccess());
        assertEquals("bind,2135567965399228418", res.getResult());
    }
}
