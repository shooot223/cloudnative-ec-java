package com.cloudcart.api.common.http;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.ResolvableType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;

/**
 * MVCの引数解決と送信元確認を登録する。<br>
 * 宣言の不整合は起動時に検出し、本文の二重読み取りを防ぐ。
 */
@Configuration(proxyBeanMethods = false)
class COM001_10HttpConfiguration implements WebMvcConfigurer {
    private final COM001_10HttpRequestSupport support;

    COM001_10HttpConfiguration(COM001_10HttpRequestSupport support) {
        this.support = support;
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(support);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 機能IDの判定にはControllerの型名だけを使い、URLや受信ヘッダーを使用しない。
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                if (handler instanceof HandlerMethod method) {
                    String name = method.getBeanType().getSimpleName();
                    if (name.matches("(APU|APA)[0-9]{3}_[0-9]{2}[A-Z].*")) {
                        request.setAttribute("ec.functionId", name.substring(0, 9));
                    }
                }
                return true;
            }
        }).addPathPatterns("/api/v1/**").order(org.springframework.core.Ordered.HIGHEST_PRECEDENCE);
        // Cookieがまだない初回発行時も本文の読み取り前に確認する。
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                if (!Set.of("GET", "HEAD", "OPTIONS").contains(request.getMethod())) {
                    support.checkOrigin(request);
                }
                return true;
            }
        }).addPathPatterns("/api/v1/guest/cart/**", "/api/v1/cart/merge");
    }

    @Bean
    SmartInitializingSingleton validateInputs(
            @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping mapping) {
        return () -> mapping.getHandlerMethods().forEach((route, method) -> {
            int bodies = 0;
            boolean parsed = false;
            for (var parameter : method.getMethodParameters()) {
                if (parameter.hasParameterAnnotation(RequestBody.class)) {
                    bodies++;
                }
                if (!support.supportsParameter(parameter)) {
                    continue;
                }
                parsed = true;
                bodies++;
                Class<?> type = ResolvableType.forMethodParameter(parameter).getGeneric(0).resolve();
                var ignored = type == null ? null : type.getAnnotation(com.fasterxml.jackson.annotation.JsonIgnoreProperties.class);
                if (parameter.getParameterType() != COM001_10ParsedHttpInput.class || type == null
                        || ignored != null && ignored.ignoreUnknown()
                        || type == Object.class || type.isPrimitive() || type.isArray() || type.isInterface()
                        || parameter.hasParameterAnnotation(Valid.class) || parameter.hasParameterAnnotation(Validated.class)
                        || type == JsonNode.class && !route.getPatternValues().equals(Set.of("/api/v1/users/initialize"))
                        || type != Void.class && type != JsonNode.class && type.getName().startsWith("java.")) {
                    throw new IllegalStateException("共通受付の引数型が不正です");
                }
            }
            if (parsed && bodies != 1) {
                throw new IllegalStateException("本文の読み取りは1回に限定してください");
            }
        });
    }
}
