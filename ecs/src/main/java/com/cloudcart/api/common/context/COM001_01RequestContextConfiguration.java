package com.cloudcart.api.common.context;

import com.cloudcart.api.common.exception.COM001_08ApiExceptionHandler;
import com.cloudcart.api.common.logging.COM001_09ApplicationLogWriter;
import jakarta.servlet.DispatcherType;
import java.util.UUID;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/** APIの同期受付時にだけ要求コンテキストを作成する。 */
@Configuration(proxyBeanMethods = false)
class COM001_01RequestContextConfiguration {
    /**
     * 認証より前にServletフィルターとして一度だけ登録する。
     * @param errors 未確定応答の例外変換処理
     * @param logs 確定済み応答の障害記録先
     * @return APIの初回受付に限定した登録設定
     */
    @Bean
    FilterRegistrationBean<COM001_01RequestContextFilter> apiRequestContextRegistration(
            COM001_08ApiExceptionHandler errors, COM001_09ApplicationLogWriter logs) {
        var filter = new COM001_01RequestContextFilter(UUID::randomUUID, errors, logs);
        var registration = new FilterRegistrationBean<>(filter);
        registration.addUrlPatterns("/api/v1/*");
        registration.setDispatcherTypes(DispatcherType.REQUEST);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
        return registration;
    }
}
