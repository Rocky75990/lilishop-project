package cn.lili.common.security.filter;

import cn.hutool.core.io.IoUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import cn.lili.modules.store.entity.dto.AdminStoreApplyDTO;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * XSS 请求内容包装器及过滤器单元测试，验证防脚本注入、属性过滤及实体还原绕过防护。
 *
 * @author Bulbasaur
 * @since 2026-11-11
 */
class XssFilterTest {

    /**
     * 验证不再执行反转义还原，防止攻击者通过 HTML 实体编码反向还原出可执行的恶意脚本标签。
     */
    @Test
    @DisplayName("防止通过 HTML 实体反向还原出恶意脚本")
    void preventsEntityBypassWithoutUnescaping() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        String entityScript = "&lt;script&gt;alert('bypass')&lt;/script&gt;";
        String entityImg = "&lt;img src=x onerror=alert(1)&gt;";

        when(request.getParameter("scriptParam")).thenReturn(entityScript);
        when(request.getParameter("imgParam")).thenReturn(entityImg);

        XssHttpServletRequestWrapper wrapper = new XssHttpServletRequestWrapper(request);

        // 核心断言：绝对不能被反转义还原成包含可执行标签的危险字符串
        assertThat(wrapper.getParameter("scriptParam")).doesNotContain("<script>");
        assertThat(wrapper.getParameter("imgParam")).doesNotContain("<img");
    }

    /**
     * 验证原生 script 标签及脚本块内容整体被安全移除，事件属性及非安全伪协议均被清洗。
     */
    @Test
    @DisplayName("过滤危险标签、事件属性及伪协议")
    void filtersScriptTagsAndMaliciousAttributes() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getParameter("rawScript")).thenReturn("<script>alert('xss')</script>");
        when(request.getParameter("maliciousImg")).thenReturn("<img src=\"https://test.com/a.png\" onerror=\"alert('xss')\">");
        when(request.getParameter("jsLink")).thenReturn("<a href=\"javascript:alert('xss')\">点击</a>");

        XssHttpServletRequestWrapper wrapper = new XssHttpServletRequestWrapper(request);

        // OWASP Sanitizer 会彻底剔除 script 标签及其内部脚本体
        assertThat(wrapper.getParameter("rawScript")).isEmpty();
        // onerror 事件属性被剔除，安全图片属性保留
        assertThat(wrapper.getParameter("maliciousImg")).doesNotContain("onerror");
        assertThat(wrapper.getParameter("maliciousImg")).contains("src=\"https://test.com/a.png\"");
        // 非法伪协议 javascript: 被剔除
        assertThat(wrapper.getParameter("jsLink")).doesNotContain("javascript:");
        assertThat(wrapper.getParameter("jsLink")).contains("点击");
    }

    /**
     * 验证合法的安全 HTML 标签正常保留，不破坏富文本内容结构。
     */
    @Test
    @DisplayName("正常保留白名单允许的安全 HTML 标签")
    void preservesSafeHtmlElements() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        String safeHtml = "<p>正文内容 <strong>加粗</strong></p>";
        when(request.getParameter("content")).thenReturn(safeHtml);

        XssHttpServletRequestWrapper wrapper = new XssHttpServletRequestWrapper(request);

        assertThat(wrapper.getParameter("content")).isEqualTo(safeHtml);
    }

    /**
     * 验证正常中文全角标点在 XSS 清洗后原样保留，不被转义为 &#xff0c; 等实体，且危险全角同形符不还原。
     */
    @Test
    @DisplayName("保留常规中文全角标点且不还原危险全角同形字符")
    void preservesSafeChineseFullwidthPunctuationWithoutUnescapingDangerousHomoglyphs() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        String chineseText = "我觉得很不错，真棒！价格（含税）：199元；满意吗？好评率100％～￥199";
        String fullwidthAngleScript = "&#xff1c;script&#xff1e;alert(1)&#xff1c;/script&#xff1e;";
        when(request.getParameter("comment")).thenReturn(chineseText);
        when(request.getParameter("homoglyph")).thenReturn(fullwidthAngleScript);

        XssHttpServletRequestWrapper wrapper = new XssHttpServletRequestWrapper(request);

        assertThat(wrapper.getParameter("comment")).isEqualTo(chineseText);
        assertThat(wrapper.getParameter("homoglyph")).doesNotContain("＜").doesNotContain("＞");
    }

    /**
     * 验证邮箱地址经 XSS 清洗后保留 @ 符号且可通过 DTO 的 @Email 校验，同时不破坏脚本过滤与双重编码防护。
     */
    @Test
    @DisplayName("保留邮箱中的 @ 符号并可通过 @Email 校验，且不引入 XSS 绕过")
    void preservesAtSignForEmailValidationWithoutWeakeningXssProtection() throws IOException {
        HttpServletRequest request = mock(HttpServletRequest.class);
        String email = "shop.admin_01-test@example.com";
        String mixedText = "联系邮箱：service@example.com，欢迎反馈！";
        String emailWithScript = "test@example.com<script>alert(1)</script>";
        String entityScriptWithAt = "&lt;script&gt;alert('a@b.com')&lt;/script&gt;";
        String doubleEncodedAt = "literal&amp;#64;example.com";
        String json = "{\"companyEmail\":\"json.user@qq.com\",\"note\":\"<script>x</script>\"}";

        when(request.getParameter("companyEmail")).thenReturn(email);
        when(request.getParameterValues("companyEmail")).thenReturn(new String[]{email});
        Map<String, String[]> paramMap = new HashMap<>();
        paramMap.put("companyEmail", new String[]{email});
        when(request.getParameterMap()).thenReturn(paramMap);
        when(request.getParameter("mixed")).thenReturn(mixedText);
        when(request.getParameter("emailWithScript")).thenReturn(emailWithScript);
        when(request.getParameter("entityScriptWithAt")).thenReturn(entityScriptWithAt);
        when(request.getParameter("doubleEncodedAt")).thenReturn(doubleEncodedAt);
        when(request.getInputStream()).thenReturn(new DelegatingServletInputStream(json.getBytes(StandardCharsets.UTF_8)));

        XssHttpServletRequestWrapper wrapper = new XssHttpServletRequestWrapper(request);

        String filteredEmail = wrapper.getParameter("companyEmail");
        assertThat(filteredEmail).isEqualTo(email);
        assertThat(wrapper.getParameterValues("companyEmail")).containsExactly(email);
        assertThat(wrapper.getParameterMap().get("companyEmail")).containsExactly(email);
        assertThat(wrapper.getParameter("mixed")).isEqualTo(mixedText);
        assertThat(wrapper.getParameter("emailWithScript")).isEqualTo("test@example.com");
        assertThat(wrapper.getParameter("entityScriptWithAt"))
                .doesNotContain("<script>")
                .contains("a@b.com");
        assertThat(wrapper.getParameter("doubleEncodedAt")).isEqualTo("literal&amp;#64;example.com");

        String filteredJson = IoUtil.read(wrapper.getInputStream(), StandardCharsets.UTF_8);
        JSONObject obj = JSONUtil.parseObj(filteredJson);
        assertThat(obj.getStr("companyEmail")).isEqualTo("json.user@qq.com");
        assertThat(obj.getStr("note")).isEmpty();

        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            AdminStoreApplyDTO dto = new AdminStoreApplyDTO();
            dto.setCompanyEmail(filteredEmail);
            Set<ConstraintViolation<AdminStoreApplyDTO>> violations = validator.validateProperty(dto, "companyEmail");
            assertThat(violations).isEmpty();
        }
    }

    /**
     * 验证多值参数、参数映射及请求头均经过统一的安全清洗。
     */
    @Test
    @DisplayName("统一处理数组参数、参数映射及请求头")
    void handlesArrayParametersAndHeaders() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        String[] values = new String[]{"<script>1</script>", "安全文本"};
        when(request.getParameterValues("arr")).thenReturn(values);

        Map<String, String[]> map = new HashMap<>();
        map.put("arr", new String[]{"<script>1</script>", "安全文本"});
        when(request.getParameterMap()).thenReturn(map);
        when(request.getHeader("X-Custom")).thenReturn("<script>header</script>");

        XssHttpServletRequestWrapper wrapper = new XssHttpServletRequestWrapper(request);

        String[] filteredValues = wrapper.getParameterValues("arr");
        assertThat(filteredValues).containsExactly("", "安全文本");

        Map<String, String[]> filteredMap = wrapper.getParameterMap();
        assertThat(filteredMap.get("arr")).containsExactly("", "安全文本");

        assertThat(wrapper.getHeader("X-Custom")).isEmpty();
    }

    /**
     * 验证标准 HTTP 协议头（如带 charset=UTF-8 的 Content-Type）保留原始值不被转义为 &#61;，
     * 同时非协议类的自定义请求头仍继续执行 XSS 清洗。
     */
    @Test
    @DisplayName("标准 HTTP 协议头保留原始语法且自定义请求头继续执行 XSS 清洗")
    void preservesStandardProtocolHeadersWhileSanitizingCustomHeaders() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        String jsonContentType = "application/json;charset=UTF-8";
        String multipartContentType = "multipart/form-data; boundary=----Boundary123=456";
        String accept = "application/json, text/plain;q=0.9, */*;q=0.8";
        String acceptLanguage = "zh-CN,zh;q=0.9";
        String authorization = "Basic dXNlcjpwYXNz==";
        String cookie = "sid=abc=123; theme=light";

        when(request.getHeader("Content-Type")).thenReturn(jsonContentType);
        when(request.getHeader("content-type")).thenReturn(multipartContentType);
        when(request.getHeader("Accept")).thenReturn(accept);
        when(request.getHeader("Accept-Language")).thenReturn(acceptLanguage);
        when(request.getHeader("Authorization")).thenReturn(authorization);
        when(request.getHeader("Cookie")).thenReturn(cookie);
        when(request.getHeader("X-Content-Type-Note")).thenReturn("<script>alert(1)</script>备注");

        XssHttpServletRequestWrapper wrapper = new XssHttpServletRequestWrapper(request);

        assertThat(wrapper.getHeader("Content-Type")).isEqualTo(jsonContentType);
        assertThat(MediaType.parseMediaType(wrapper.getHeader("Content-Type")))
                .isEqualTo(MediaType.parseMediaType(jsonContentType));
        assertThat(wrapper.getHeader("content-type")).isEqualTo(multipartContentType);
        assertThat(wrapper.getHeader("Accept")).isEqualTo(accept);
        assertThat(wrapper.getHeader("Accept-Language")).isEqualTo(acceptLanguage);
        assertThat(wrapper.getHeader("Authorization")).isEqualTo(authorization);
        assertThat(wrapper.getHeader("Cookie")).isEqualTo(cookie);
        assertThat(wrapper.getHeader("X-Content-Type-Note")).isEqualTo("备注");
    }

    /**
     * 验证 JSON 请求体输入流中的 XSS 内容被正确清洗且实体不会被反转义还原。
     */
    @Test
    @DisplayName("清洗 JSON RequestBody 输入流中的 XSS 载荷")
    void filtersJsonRequestBodyInInputStream() throws IOException {
        HttpServletRequest request = mock(HttpServletRequest.class);
        String json = "{\"title\":\"&lt;script&gt;test&lt;/script&gt;\",\"content\":\"<script>alert(1)</script>\",\"count\":10}";
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);

        when(request.getInputStream()).thenReturn(new DelegatingServletInputStream(bytes));

        XssHttpServletRequestWrapper wrapper = new XssHttpServletRequestWrapper(request);
        ServletInputStream in = wrapper.getInputStream();
        String resultJson = IoUtil.read(in, StandardCharsets.UTF_8);

        JSONObject obj = JSONUtil.parseObj(resultJson);
        assertThat(obj.getStr("content")).isEmpty();
        // 实体编码不能还原成真实的 <script>
        assertThat(obj.getStr("title")).doesNotContain("<script>");
        assertThat(obj.getInt("count")).isEqualTo(10);
    }

    /**
     * 验证 IM WebSocket 新端点 /lili/webSocket 与历史前缀 GET 握手请求均保留原始 Sec-WebSocket-Key 等头部，不被 HTML 转义破坏握手。
     */
    @Test
    @DisplayName("IM WebSocket 握手请求保留原始请求头")
    void preservesWebSocketHandshakeHeaders() throws Exception {
        String wsKey = "dGhlIHNhbXBsZSBub25jZQ==";
        XssFilter filter = new XssFilter();

        for (String path : new String[]{"/lili/webSocket", "/lili/webSocket/test-token"}) {
            org.springframework.mock.web.MockHttpServletRequest request =
                    new org.springframework.mock.web.MockHttpServletRequest("GET", path);
            request.addHeader("Sec-WebSocket-Key", wsKey);
            request.addHeader("Upgrade", "websocket");
            request.addHeader("Connection", "Upgrade");

            filter.doFilter(request, new org.springframework.mock.web.MockHttpServletResponse(),
                    (filtered, response) -> {
                        assertThat(filtered).isSameAs(request);
                        assertThat(((HttpServletRequest) filtered).getHeader("Sec-WebSocket-Key")).isEqualTo(wsKey);
                    });
        }
    }

    /**
     * 验证非边界相似路径与非 GET 请求不会误命中 WebSocket 放行白名单，仍需经过 XSS 过滤包装。
     */
    @Test
    @DisplayName("非 WebSocket 握手路径或非 GET 请求不绕过 XSS 过滤")
    void doesNotBypassXssFilterForSimilarPathOrNonGetMethod() throws Exception {
        XssFilter filter = new XssFilter();

        org.springframework.mock.web.MockHttpServletRequest similarPathReq =
                new org.springframework.mock.web.MockHttpServletRequest("GET", "/lili/webSocketFake");
        filter.doFilter(similarPathReq, new org.springframework.mock.web.MockHttpServletResponse(),
                (filtered, response) -> assertThat(filtered).isInstanceOf(XssHttpServletRequestWrapper.class));

        org.springframework.mock.web.MockHttpServletRequest postReq =
                new org.springframework.mock.web.MockHttpServletRequest("POST", "/lili/webSocket");
        filter.doFilter(postReq, new org.springframework.mock.web.MockHttpServletResponse(),
                (filtered, response) -> assertThat(filtered).isInstanceOf(XssHttpServletRequestWrapper.class));
    }

    private static class DelegatingServletInputStream extends ServletInputStream {

        private final ByteArrayInputStream sourceStream;

        public DelegatingServletInputStream(byte[] data) {
            this.sourceStream = new ByteArrayInputStream(data);
        }

        @Override
        public boolean isFinished() {
            return sourceStream.available() == 0;
        }

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void setReadListener(ReadListener readListener) {
        }

        @Override
        public int read() {
            return sourceStream.read();
        }
    }
}
