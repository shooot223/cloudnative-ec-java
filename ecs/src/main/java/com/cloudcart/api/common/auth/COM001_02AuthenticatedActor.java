package com.cloudcart.api.common.auth;

import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * 認証済みの主体を同期処理に渡す。<br>
 * 照合に成功した属性だけを保持し、トークンを文字列表示やJSONから除外する。
 *
 * @param actorType ルートが要求した領域
 * @param subject 検証済みの本人識別子
 * @param issuer 検証済みの発行元
 * @param clientId 許可済みのクライアントID
 * @param accessToken 外部呼び出し用のアクセストークン
 */
public record COM001_02AuthenticatedActor(COM001_02ExpectedActor actorType, String subject,
        String issuer, String clientId, @JsonIgnore String accessToken) {
    /**
     * 要求内で認証済み主体を共有するキー。<br>
     * 認証成功時のみ後続のControllerが参照する。
     */
    public static final String ATTRIBUTE = "ec.authenticatedActor";

    /** {@inheritDoc} */
    @Override
    public String toString() {
        return "COM001_02AuthenticatedActor[" + actorType + "]";
    }
}
