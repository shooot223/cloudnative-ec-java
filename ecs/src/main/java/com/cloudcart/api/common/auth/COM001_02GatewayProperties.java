package com.cloudcart.api.common.auth;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Positive;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Gatewayとの認証連携設定を起動時に検証する。<br>
 * 内部ヘッダーの上書きと直接アクセス遮断を確認した環境だけで信頼を有効化する。
 *
 * @param trusted 検証済みヘッダーを信頼できる環境か
 * @param userIssuer 会員用の発行元
 * @param adminIssuer 管理者用の発行元
 * @param userClientIds 会員用に許可するクライアントID
 * @param adminClientIds 管理者用に許可するクライアントID
 * @param maxAuthorizationLength Bearer接頭辞を含む認証ヘッダーの上限文字数
 */
@Validated
@ConfigurationProperties("app.gateway")
record COM001_02GatewayProperties(boolean trusted, @NotBlank String userIssuer, @NotBlank String adminIssuer,
        @NotEmpty Set<@NotBlank String> userClientIds, @NotEmpty Set<@NotBlank String> adminClientIds,
        @Positive int maxAuthorizationLength) {
    /**
     * 領域間で発行元が重複していないか確認する。<br>
     * 発行元の欠落は各項目の必須制約でも検出する。
     *
     * @return 会員・管理者の発行元が異なる場合はtrue
     */
    @AssertTrue(message = "会員用と管理者用の発行元は別々に指定してください")
    public boolean isIssuerSeparated() {
        return userIssuer != null && !userIssuer.equals(adminIssuer);
    }
}
