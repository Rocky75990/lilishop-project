package cn.lili.message;

/**
 * 消息通道 SPI（Week 2.5）。
 * <p>
 * {@link LiliMessageTemplate} 负责消息编排（序列化、afterCommit、重试、补偿队列），
 * 实际"写入通道"由实现类完成：{@code redis}（Redis Stream/ZSet，默认）或 {@code rocketmq}（延迟级别）。
 * 切换方式：配置 {@code lili.message.provider=redis|rocketmq}，业务发送方代码零改动。
 * </p>
 */
public interface MessageTransport {

    /** 通道名称：redis / rocketmq */
    String name();

    /**
     * 将一条已序列化的消息写入通道。
     *
     * @param topic            业务主题名
     * @param json             序列化后的 QueueMessage JSON
     * @param dueEpochSeconds  延时消息到期时间戳（秒），{@code null} 表示即时消息
     * @throws Exception 写入失败（由模板统一重试/补偿）
     */
    void send(String topic, String json, Long dueEpochSeconds) throws Exception;
}
