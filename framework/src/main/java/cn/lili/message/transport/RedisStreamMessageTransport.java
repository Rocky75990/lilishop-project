package cn.lili.message.transport;

import cn.lili.message.LiliMessageTemplate;
import cn.lili.message.MessageTransport;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.connection.RedisStreamCommands;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Collections;

/**
 * Redis Stream / ZSet 消息通道（默认）。
 * <p>即时消息 XADD 写入 Stream（近似 MAXLEN 裁剪），延时消息按到期时间戳写入 ZSet，由消费端原子搬运。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "lili.message", name = "provider", havingValue = "redis", matchIfMissing = true)
public class RedisStreamMessageTransport implements MessageTransport {

    private final StringRedisTemplate stringRedisTemplate;

    @Override
    public String name() {
        return "redis";
    }

    @Override
    public void send(String topic, String json, Long dueEpochSeconds) {
        if (dueEpochSeconds != null) {
            stringRedisTemplate.opsForZSet().add(LiliMessageTemplate.DELAY_KEY, json, dueEpochSeconds);
            return;
        }
        addToStream(LiliMessageTemplate.STREAM_PREFIX + topic, json);
    }

    /**
     * 通过 XADD 写入 Redis Stream，并附带近似 MAXLEN 裁剪限制。
     */
    private void addToStream(String streamKey, String json) {
        byte[] keyBytes = streamKey.getBytes(StandardCharsets.UTF_8);
        byte[] fieldBytes = LiliMessageTemplate.PAYLOAD_FIELD.getBytes(StandardCharsets.UTF_8);
        byte[] valueBytes = json.getBytes(StandardCharsets.UTF_8);
        stringRedisTemplate.execute((RedisCallback<RecordId>) connection -> connection.streamCommands().xAdd(
                StreamRecords.rawBytes(Collections.singletonMap(fieldBytes, valueBytes)).withStreamKey(keyBytes),
                RedisStreamCommands.XAddOptions.maxlen(LiliMessageTemplate.MAX_STREAM_LENGTH).approximateTrimming(true)
        ));
    }
}
