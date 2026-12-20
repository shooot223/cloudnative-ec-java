package com.cloudcart.api.common.cognito;

import com.cloudcart.api.common.exception.COM001_08ApiException;
import static com.cloudcart.api.common.exception.COM001_08ApiException.COM001_08ErrorCode.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.exception.ApiCallAttemptTimeoutException;
import software.amazon.awssdk.core.exception.ApiCallTimeoutException;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.cognitoidentityprovider.CognitoIdentityProviderClient;
import software.amazon.awssdk.services.cognitoidentityprovider.model.*;

/**
 * Cognitoの本人属性を取得する。<br>
 * 同名属性と欠損値を保持し、本人一致やメール確認済みの判定を呼び出し元に委ねる。
 */
@Component
public final class COM001_06CognitoUserClient {
    /** 登録処理が参照する属性名。<br>
     * これ以外の属性を内部DTOへ転記しない。
     */
    private static final Set<String> NAMES = Set.of("sub", "name", "email", "email_verified");
    private final CognitoIdentityProviderClient sdk;

    COM001_06CognitoUserClient(CognitoIdentityProviderClient sdk) {
        this.sdk = sdk;
    }

    /**
     * 本人属性の受信値を保持する。<br>
     * ログへの値の混入を防ぐため文字列表現は属性名に限定する。
     *
     * @param name 属性名
     * @param value 未加工の属性値。欠損時はnull
     */
    public record COM001_06CognitoAttribute(String name, String value) {
        @Override
        public String toString() {
            return name;
        }
    }

    /**
     * 会員登録用の属性一覧を保持する。<br>
     * 同名属性を含む受信順を維持する。
     *
     * @param attributes 対象属性の不変リスト
     */
    public record COM001_06CognitoUserAttributes(List<COM001_06CognitoAttribute> attributes) {
        public COM001_06CognitoUserAttributes {
            attributes = List.copyOf(attributes);
        }
    }

    /**
     * 会員アクセストークンでGetUserを実行する。<br>
     * SDKによる再試行の終了後に例外を分類し、原因を保持する。
     *
     * @param accessToken Bearer接頭辞を除いたトークン
     * @return 登録に使う4属性の受信結果
     * @throws IllegalArgumentException トークンが未指定または空白の場合
     * @throws COM001_08ApiException Cognito呼び出しや応答構造の確認に失敗した場合
     */
    public COM001_06CognitoUserAttributes getUser(String accessToken) {
        if (accessToken == null || accessToken.isBlank()) {
            throw new IllegalArgumentException("アクセストークンが未指定です");
        }
        try {
            var response = sdk.getUser(GetUserRequest.builder().accessToken(accessToken).build());
            var attributes = new ArrayList<COM001_06CognitoAttribute>();
            // Map化すると同名属性が失われるため受信順に追加する。
            for (var item : response.userAttributes()) {
                if (NAMES.contains(item.name())) {
                    attributes.add(new COM001_06CognitoAttribute(item.name(), item.value()));
                }
            }
            return new COM001_06CognitoUserAttributes(attributes);
        } catch (NotAuthorizedException | UserNotFoundException | PasswordResetRequiredException e) {
            throw new COM001_08ApiException(UNAUTHENTICATED, e);
        } catch (UserNotConfirmedException e) {
            throw new COM001_08ApiException(EMAIL_CONFIRMATION_REQUIRED, e);
        } catch (TooManyRequestsException e) {
            throw new COM001_08ApiException(RATE_LIMIT_EXCEEDED, e);
        } catch (CognitoIdentityProviderException e) {
            throw new COM001_08ApiException(e.statusCode() >= 500 || e instanceof InternalErrorException
                    ? COGNITO_UNAVAILABLE : INTERNAL_ERROR, e);
        } catch (SdkClientException e) {
            boolean temporary = e instanceof ApiCallTimeoutException || e instanceof ApiCallAttemptTimeoutException
                    || e.getCause() instanceof IOException || e.retryable();
            throw new COM001_08ApiException(temporary ? COGNITO_UNAVAILABLE : INTERNAL_ERROR, e);
        } catch (RuntimeException e) {
            throw new COM001_08ApiException(INTERNAL_ERROR, e);
        }
    }
}
