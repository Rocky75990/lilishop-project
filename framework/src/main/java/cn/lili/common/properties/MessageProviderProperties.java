package cn.lili.common.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 消息通道选型配置（Week 2.5）。
 * <p>绑定前缀 {@code lili.message}：{@code provider=redis|rocketmq} 切换消息通道，RocketMQ 相关连接参数同前缀。</p>
 */
@Data
@ConfigurationProperties(prefix = "lili.message")
public class MessageProviderProperties {

    /** 消息通道：redis（默认，Redis Stream/ZSet）或 rocketmq */
    private String provider = "redis";

    /** RocketMQ NameServer 地址 */
    private String rocketmqNameServer = "127.0.0.1:9876";

    /** RocketMQ 生产者组 */
    private String rocketmqProducerGroup = "lili_producer_group";

    /** RocketMQ 消费者组 */
    private String rocketmqConsumerGroup = "lili_consumer_group";
}
