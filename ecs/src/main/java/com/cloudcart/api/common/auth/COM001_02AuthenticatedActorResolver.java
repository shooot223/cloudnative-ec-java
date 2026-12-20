package com.cloudcart.api.common.auth;

import static com.cloudcart.api.common.exception.COM001_08ApiException.COM001_08ErrorCode.INTERNAL_ERROR;
import static com.cloudcart.api.common.exception.COM001_08ApiException.COM001_08ErrorCode.UNAUTHENTICATED;

import com.cloudcart.api.common.exception.COM001_08ApiException;
import com.cloudcart.api.common.exception.COM001_08ApiException.COM001_08ErrorCode;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Gateway検証済みの主体を対象領域と照合する。<br>
 * JWTの署名検証はGatewayに委ね、トークン本文を本人情報の取得に使わない。
 */
@Component
public final class COM001_02AuthenticatedActorResolver {
    /**
     * 許可するBearerヘッダーの全体形式。<br>
     * 半角空白1個の後に空でない3要素を要求する。
     */
    private static final Pattern BEARER = Pattern.compile(
            "(?i:Bearer) ([A-Za-z0-9_-]+[.][A-Za-z0-9_-]+[.][A-Za-z0-9_-]+)");

    private final COM001_02GatewayProperties gateway;

    COM001_02AuthenticatedActorResolver(COM001_02GatewayProperties gateway) {
        this.gateway = gateway;
    }

    /**
     * 要求に対応する本人情報を確定する。<br>
     * 認証形式、内部属性、要求領域の順に検証し、最初の不備で終了する。
     *
     * @param input 加工前の受信ヘッダー
     * @param expectedActor サーバー側で定めた対象領域
     * @return 対象領域と一致した本人情報
     * @throws COM001_08ApiException 認証不正または内部連携不備の場合
     */
    public COM001_02AuthenticatedActor resolve(COM001_02AuthHeaderInput input, COM001_02ExpectedActor expectedActor) {
        if (input == null || expectedActor == null || !gateway.trusted()) {
            throw new COM001_08ApiException(INTERNAL_ERROR, null);
        }

        // 認証形式が不正な場合は、内部属性の不足より先に認証エラーを返す。
        String authorization = single(input.authorizationValues(), gateway.maxAuthorizationLength(), UNAUTHENTICATED);
        var bearer = BEARER.matcher(authorization);
        if (!bearer.matches()) {
            throw new COM001_08ApiException(UNAUTHENTICATED, null);
        }

        // Gatewayが上書きする属性の欠落・重複は内部連携の不備として扱う。
        String subject = verified(input.subValues(), 128);
        String issuer = verified(input.issuerValues(), 2048);
        String clientId = verified(input.clientIdValues(), 128);
        String tokenUse = verified(input.tokenUseValues(), 16);

        // 別領域の発行元やクライアントへの切り替えは行わない。
        boolean matches = switch (expectedActor) {
            case USER -> issuer.equals(gateway.userIssuer()) && gateway.userClientIds().contains(clientId);
            case ADMIN -> issuer.equals(gateway.adminIssuer()) && gateway.adminClientIds().contains(clientId);
        };
        if (!matches || !"access".equals(tokenUse)) {
            throw new COM001_08ApiException(UNAUTHENTICATED, null);
        }
        return new COM001_02AuthenticatedActor(expectedActor, subject, issuer, clientId, bearer.group(1));
    }

    /**
     * 内部ヘッダーの文字種を確認する。<br>
     * 空白・制御文字および複数値の結合を示すカンマを拒否する。
     *
     * @param values 同名ヘッダーの全受信値
     * @param max 最大文字数
     * @return 検証済みの原文
     * @throws COM001_08ApiException 内部属性が不正な場合
     */
    private static String verified(List<String> values, int max) {
        String value = single(values, max, INTERNAL_ERROR);
        if (value.codePoints().anyMatch(c -> c == ',' || Character.isWhitespace(c)
                || Character.isSpaceChar(c) || Character.isISOControl(c))) {
            throw new COM001_08ApiException(INTERNAL_ERROR, null);
        }
        return value;
    }

    /**
     * ヘッダーの件数と長さを確認する。<br>
     * 値が同じでも重複は許可しない。
     *
     * @param values 受信値一覧
     * @param max 最大文字数
     * @param code ヘッダーの役割に応じたエラー分類
     * @return 受信した唯一の値
     * @throws COM001_08ApiException 件数または長さが不正な場合
     */
    private static String single(List<String> values, int max, COM001_08ErrorCode code) {
        if (values == null || values.size() != 1) {
            throw new COM001_08ApiException(code, null);
        }
        String value = values.getFirst();
        if (value == null || value.isEmpty() || value.codePointCount(0, value.length()) > max) {
            throw new COM001_08ApiException(code, null);
        }
        return value;
    }
}
