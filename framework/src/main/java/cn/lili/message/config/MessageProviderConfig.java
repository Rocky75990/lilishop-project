package cn.lili.message.config;

import cn.lili.common.properties.MessageProviderProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 消息通道选型配置注册（Week 2.5）。
 */
@Configuration
@EnableConfigurationProperties(MessageProviderProperties.class)
public class MessageProviderConfig {
}
