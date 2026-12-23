package com.youmai.erp.common.config;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.protocol.ProtocolVersion;
import org.springframework.boot.autoconfigure.data.redis.LettuceClientConfigurationBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RedisInfraConfig {

    /**
     * 强制使用 RESP2 协议，确保与本机 Windows Redis 3.0.504 及 Docker Redis 7.x 100% 兼容。
     */
    @Bean
    public LettuceClientConfigurationBuilderCustomizer lettuceResp2Customizer() {
        return builder -> builder.clientOptions(
                ClientOptions.builder()
                        .protocolVersion(ProtocolVersion.RESP2)
                        .build()
        );
    }
}
