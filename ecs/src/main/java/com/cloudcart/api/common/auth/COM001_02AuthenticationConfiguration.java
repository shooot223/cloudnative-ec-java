package com.cloudcart.api.common.auth;

import static com.cloudcart.api.common.auth.COM001_02ExpectedActor.ADMIN;
import static com.cloudcart.api.common.auth.COM001_02ExpectedActor.USER;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 共通受付で各APIの認証領域を決定する。<br>
 * 要求追跡フィルターの後、Controllerの引数解決より前にSpring MVCのルートで照合する。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(COM001_02GatewayProperties.class)
class COM001_02AuthenticationConfiguration implements WebMvcConfigurer {
    private final COM001_02AuthenticatedActorResolver resolver;

    COM001_02AuthenticationConfiguration(COM001_02AuthenticatedActorResolver resolver) {
        this.resolver = resolver;
    }

    /**
     * 認証必須のルートにだけ照合処理を登録する。<br>
     * 公開商品・ゲストを含む全APIで以前の判定結果を破棄する。
     *
     * @param registry MVCの受付処理登録先
     */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 前の処理で設定された主体を公開ルートや認証失敗後に残さない。
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                request.removeAttribute(COM001_02AuthenticatedActor.ATTRIBUTE);
                return true;
            }
        }).addPathPatterns("/api/v1/**").order(Ordered.HIGHEST_PRECEDENCE);

        // URLの照合はControllerと同じMVCのパスマッチングに任せる。
        registry.addInterceptor(new COM001_02ActorInterceptor(USER, resolver))
                .addPathPatterns("/api/v1/users/**", "/api/v1/cart/**", "/api/v1/checkout/**",
                        "/api/v1/orders/**", "/api/v1/operations/**")
                .order(Ordered.HIGHEST_PRECEDENCE + 1);
        registry.addInterceptor(new COM001_02ActorInterceptor(ADMIN, resolver))
                .addPathPatterns("/api/v1/admin/**")
                .order(Ordered.HIGHEST_PRECEDENCE + 1);
    }

    /**
     * 認証結果を現在の要求に限定して共有する。<br>
     * 失敗時の例外は追跡フィルター経由で共通例外処理に渡す。
     *
     * @param expectedActor ルートが要求する本人の領域
     * @param resolver 認証ヘッダーの照合先
     */
    private record COM001_02ActorInterceptor(COM001_02ExpectedActor expectedActor,
            COM001_02AuthenticatedActorResolver resolver) implements HandlerInterceptor {
        /**
         * 照合に成功した場合だけ主体を保持する。<br>
         * 本文やHTTPセッションにはアクセスしない。
         *
         * @param request 対象のAPI要求
         * @param response 現在の応答
         * @param handler 後続の処理先
         * @return 認証成功時にtrue
         * @throws com.cloudcart.api.common.exception.COM001_08ApiException 認証に失敗した場合
         */
        @Override
        public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
            var actor = resolver.resolve(COM001_02AuthHeaderInput.from(request), expectedActor);
            request.setAttribute(COM001_02AuthenticatedActor.ATTRIBUTE, actor);
            return true;
        }
    }
}
