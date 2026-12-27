package cn.lili.message.transport;

import cn.lili.common.properties.MessageProviderProperties;
import cn.lili.message.MessageTransport;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

/**
 * RocketMQ 消息通道（Week 2.5）。
 * <p>
 * 与 Redis 通道共享同一套 {@code LiliMessageTemplate} 编排（afterCommit / 重试 / 本地补偿），
 * 仅替换最终写入：即时消息走 {@code DefaultMQProducer.send}，延时消息映射为 RocketMQ 延迟级别（1s~2h 共 18 级）。
 * 业务发送方零改动，配置 {@code lili.message.provider=rocketmq} 生效。
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "lili.message", name = "provider", havingValue = "rocketmq")
public class RocketMQMessageTransport implements MessageTransport {

    /** RocketMQ 延迟级别对应秒数（1~18 级） */
    private static final long[] LEVEL_SECONDS = {
            1L, 5L, 10L, 30L, 60L, 120L, 180L, 240L, 300L, 360L,
            420L, 480L, 540L, 600L, 1200L, 1800L, 3600L, 7200L
    };

    private final MessageProviderProperties properties;

    private volatile DefaultMQProducer producer;

    @Override
    public String name() {
        return "rocketmq";
    }

    @Override
    public void send(String topic, String json, Long dueEpochSeconds) throws Exception {
        DefaultMQProducer p = producer();
        org.apache.rocketmq.common.message.Message message =
                new org.apache.rocketmq.common.message.Message(topic, "*", json.getBytes(StandardCharsets.UTF_8));
        if (dueEpochSeconds != null) {
            long delaySeconds = Math.max(1L, dueEpochSeconds - Instant.now().getEpochSecond());
            int level = secondsToLevel(delaySeconds);
            log.debug("rocketmq 延时消息 topic={}, delaySeconds={}, level={}", topic, delaySeconds, level);
            message.setDelayTimeLevel(level);
        }
        p.send(message);
    }

    private DefaultMQProducer producer() throws Exception {
        if (producer == null) {
            synchronized (this) {
                if (producer == null) {
                    DefaultMQProducer p = new DefaultMQProducer(properties.getRocketmqProducerGroup());
                    p.setNamesrvAddr(properties.getRocketmqNameServer());
                    p.setSendMsgTimeout(3000);
                    p.setRetryTimesWhenSendFailed(2);
                    p.start();
                    producer = p;
                    log.info("RocketMQ producer 已启动 group={}, namesrv={}",
                            properties.getRocketmqProducerGroup(), properties.getRocketmqNameServer());
                }
            }
        }
        return producer;
    }

    /**
     * 将延时秒数映射为 RocketMQ 延迟级别（取不小于目标秒数的最小级别，超上限取最大级别）。
     */
    private int secondsToLevel(long seconds) {
        for (int i = 0; i < LEVEL_SECONDS.length; i++) {
            if (seconds <= LEVEL_SECONDS[i]) {
                return i + 1;
            }
        }
        return LEVEL_SECONDS.length;
    }

    @PreDestroy
    public void shutdown() {
        if (producer != null) {
            producer.shutdown();
        }
    }
}
