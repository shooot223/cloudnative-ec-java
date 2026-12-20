package com.cloudcart.api.common.cognito;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.http.apache.ApacheHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.retries.StandardRetryStrategy;
import software.amazon.awssdk.services.cognitoidentityprovider.CognitoIdentityProviderClient;

/**
 * 会員用のCognitoクライアントを構成する。<br>
 * タイムアウトと再試行をSDK側に集約し、接続プールを共有する。
 */
@Configuration(proxyBeanMethods = false)
class COM001_06CognitoConfiguration {
    @Bean
    CognitoIdentityProviderClient cognitoClient(@Value("${app.cognito.region}") String region) {
        return CognitoIdentityProviderClient.builder()
                .region(Region.of(region))
                .httpClientBuilder(ApacheHttpClient.builder()
                        .connectionTimeout(Duration.ofSeconds(1))
                        .socketTimeout(Duration.ofSeconds(2))
                        .connectionAcquisitionTimeout(Duration.ofSeconds(1)))
                .overrideConfiguration(config -> config.apiCallTimeout(Duration.ofSeconds(8))
                        .apiCallAttemptTimeout(Duration.ofSeconds(3))
                        .retryStrategy(StandardRetryStrategy.builder().maxAttempts(2).build()))
                .build();
    }
}
