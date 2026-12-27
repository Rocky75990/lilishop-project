package cn.lili.modules.search.spi.elasticsearch;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Elasticsearch 搜索引擎连接与索引配置。
 *
 * @author Week2 改造
 * @since 2026-12-24
 */
@Data
@ConfigurationProperties(prefix = "lili.search.elasticsearch")
public class ElasticsearchProperties {

    /** ES 服务地址 */
    private String host = "127.0.0.1";

    /** ES HTTP 端口 */
    private int port = 9200;

    /** 协议 http/https */
    private String scheme = "http";

    /** 商品索引名 */
    private String index = "lili_goods_index";

    /** 用户名（本地未启用安全时为空） */
    private String username;

    /** 密码（本地未启用安全时为空） */
    private String password;
}
