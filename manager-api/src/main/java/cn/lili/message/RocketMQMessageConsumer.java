package cn.lili.message;

import cn.lili.common.properties.MessageProviderProperties;
import cn.lili.common.properties.MessageTopicProperties;
import com.alibaba.fastjson2.JSON;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.common.message.MessageExt;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * RocketMQ 消息消费者（Week 2.5）。
 * <p>
 * 与 Redis Stream 消费者互斥（{@code lili.message.provider=rocketmq} 时启用）：
 * 消费 8 个业务主题，反序列化 {@link QueueMessage} 后复用同一 {@link MessageDispatcher} 分发到业务监听器，
 * 业务处理失败返回 {@code RECONSUME_LATER} 由 Broker 重试（默认 16 次），重试耗尽自动进死信队列。
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "lili.message.consumer.enabled", havingValue = "true")
@ConditionalOnProperty(prefix = "lili.message", name = "provider", havingValue = "rocketmq")
public class RocketMQMessageConsumer {

    private final MessageProviderProperties providerProperties;
    private final MessageTopicProperties topicProperties;
    private final MessageDispatcher messageDispatcher;

    private volatile DefaultMQPushConsumer consumer;

    @EventListener(ApplicationReadyEvent.class)
    public void start() throws Exception {
        DefaultMQPushConsumer c = new DefaultMQPushConsumer(providerProperties.getRocketmqConsumerGroup());
        c.setNamesrvAddr(providerProperties.getRocketmqNameServer());
        c.setConsumeMessageBatchMaxSize(10);
        c.setConsumeThreadMin(2);
        c.setConsumeThreadMax(4);
        for (String topic : businessTopics()) {
            c.subscribe(topic, "*");
        }
        c.registerMessageListener((MessageListenerConcurrently) (msgs, context) -> {
            for (MessageExt ext : msgs) {
                try {
                    String body = new String(ext.getBody(), StandardCharsets.UTF_8);
                    QueueMessage queueMessage = JSON.parseObject(body, QueueMessage.class);
                    if (queueMessage == null || queueMessage.getTopic() == null) {
                        log.warn("rocketmq 消息解析为空或缺少主题, msgId={}", ext.getMsgId());
                        continue;
                    }
                    messageDispatcher.dispatch(queueMessage);
                } catch (Exception e) {
                    log.error("rocketmq 消息消费失败, msgId={}, topic={}, tags={}", ext.getMsgId(), ext.getTopic(), ext.getTags(), e);
                    // 交由 Broker 按消费组策略重试，重试耗尽自动进入死信队列
                    return ConsumeConcurrentlyStatus.RECONSUME_LATER;
                }
            }
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        });
        c.start();
        consumer = c;
        log.info("RocketMQ consumer 已启动 group={}, namesrv={}, topics={}",
                providerProperties.getRocketmqConsumerGroup(), providerProperties.getRocketmqNameServer(), businessTopics());
    }

    private List<String> businessTopics() {
        List<String> topics = new ArrayList<>(8);
        topics.add(topicProperties.getPromotionTopic());
        topics.add(topicProperties.getOrderTopic());
        topics.add(topicProperties.getGoodsTopic());
        topics.add(topicProperties.getMemberTopic());
        topics.add(topicProperties.getNoticeTopic());
        topics.add(topicProperties.getStoreTopic());
        topics.add(topicProperties.getAfterSaleTopic());
        topics.add(topicProperties.getStockFlowTopic());
        return topics;
    }

    @PreDestroy
    public void shutdown() {
        if (consumer != null) {
            consumer.shutdown();
        }
    }
}
