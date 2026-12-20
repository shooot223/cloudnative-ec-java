package com.cloudcart.api.common.auth;

import static com.cloudcart.api.common.auth.COM001_02ExpectedActor.ADMIN;
import static com.cloudcart.api.common.auth.COM001_02ExpectedActor.USER;
import static org.junit.jupiter.api.Assertions.*;

import com.cloudcart.api.common.exception.COM001_08ApiException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

/**
 * 認証ヘッダーの形式と領域の分離を検証する。<br>
 * 合成した検証済み属性だけで実行し、外部サービスには接続しない。
 */
class COM001_02AuthenticatedActorResolverTest {
    private final String sub = UUID.randomUUID().toString();
    private final String bearer = "Bearer aaa.bbb.ccc";
    private final COM001_02GatewayProperties settings = new COM001_02GatewayProperties(true,
            "https://user.test", "https://admin.test", Set.of("web", "mobile"), Set.of("admin"), 16384);
    private final COM001_02AuthenticatedActorResolver resolver = new COM001_02AuthenticatedActorResolver(settings);

    /**
     * 会員領域のテスト入力を生成する。<br>
     * 発行元・クライアント・用途は許可済みの値を使用する。
     *
     * @param authorization 認証ヘッダーの全受信値
     * @param subjects 本人識別子の全受信値
     * @return 会員照合に渡す入力
     */
    private COM001_02AuthHeaderInput member(List<String> authorization, List<String> subjects) {
        return new COM001_02AuthHeaderInput(authorization, subjects, List.of(settings.userIssuer()),
                List.of("mobile"), List.of("access"));
    }

    /**
     * 認証失敗の分類を確認する。<br>
     * 例外メッセージには公開コードだけが入ることを確かめる。
     *
     * @param input 受信ヘッダー
     * @param expected ルートの対象領域
     * @param code 期待するエラーコード
     */
    private void rejects(COM001_02AuthHeaderInput input, COM001_02ExpectedActor expected, String code) {
        var error = assertThrows(COM001_08ApiException.class, () -> resolver.resolve(input, expected));
        assertEquals(code, error.getMessage());
    }

    @Test
    @DisplayName("COM001_02_01_000 会員主体の解決")
    void resolvesMember() {
        var input = member(List.of(bearer), List.of(sub));
        var actor = resolver.resolve(input, USER);
        assertEquals(USER, actor.actorType());
        assertEquals(sub, actor.subject());
        assertEquals(settings.userIssuer(), actor.issuer());
        assertEquals("mobile", actor.clientId());
        assertEquals("aaa.bbb.ccc", actor.accessToken());
        var json = JsonMapper.builder().build();
        for (Object value : List.of(input, actor)) {
            assertFalse(value.toString().contains(actor.accessToken()));
            assertFalse(json.writeValueAsString(value).contains(actor.accessToken()));
        }
    }

    @Test
    @DisplayName("COM001_02_01_001 管理者主体の解決")
    void resolvesAdmin() {
        var input = new COM001_02AuthHeaderInput(List.of("bEaReR Ab-._9.C"), List.of(sub),
                List.of(settings.adminIssuer()), List.of("admin"), List.of("access"));
        var actor = resolver.resolve(input, ADMIN);
        assertEquals(ADMIN, actor.actorType());
        assertEquals(sub, actor.subject());
        assertEquals("Ab-._9.C", actor.accessToken());
        rejects(input, USER, "UNAUTHENTICATED");
    }

    @Test
    @DisplayName("COM001_02_02_000 同一の認証ヘッダーでも重複を拒否")
    void rejectsDuplicateAuthorization() {
        rejects(member(List.of(bearer, bearer), List.of(sub)), USER, "UNAUTHENTICATED");
    }

    @Test
    @DisplayName("COM001_02_02_001 管理者ルートでは会員プールを拒否")
    void rejectsOtherPool() {
        rejects(member(List.of(bearer), List.of(sub)), ADMIN, "UNAUTHENTICATED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "Bearer ", "Bearer  a.b.c", "Bearer a.b", "Bearer a..c",
            "Bearer a.b.c,d", "Bearer a.b.c\n", "Bearer a.b.c=", "Bearer a.b.c.d", "Basic a.b.c"})
    void rejectsMalformedAuthorizationBeforeMissingAttributes(String value) {
        rejects(member(List.of(value), List.of()), USER, "UNAUTHENTICATED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "a b", "a,b", "abc\t", "abc\u00a0", "a\u007fb", "a\rb"})
    void rejectsInvalidSubject(String value) {
        rejects(member(List.of(bearer), List.of(value)), USER, "INTERNAL_ERROR");
    }

    @Test
    void checksLengthIncludingBearerPrefix() {
        String limit = "Bearer a.b." + "c".repeat(16384 - 11);
        var actor = resolver.resolve(member(List.of(limit), List.of("s".repeat(128))), USER);
        assertEquals(128, actor.subject().length());
        rejects(member(List.of(limit + "c"), List.of(sub)), USER, "UNAUTHENTICATED");
        rejects(member(List.of(limit), List.of("s".repeat(129))), USER, "INTERNAL_ERROR");
    }

    @Test
    void distinguishesInternalFailuresFromInvalidCredentials() {
        rejects(null, USER, "INTERNAL_ERROR");
        rejects(member(List.of(bearer), List.of(sub)), null, "INTERNAL_ERROR");
        rejects(member(List.of(), List.of(sub)), USER, "UNAUTHENTICATED");
        rejects(member(List.of(bearer), List.of(sub, sub)), USER, "INTERNAL_ERROR");
        rejects(member(List.of(bearer), null), USER, "INTERNAL_ERROR");
        rejects(new COM001_02AuthHeaderInput(List.of(bearer), List.of(sub), List.of(settings.userIssuer()),
                List.of("web"), List.of("id")), USER, "UNAUTHENTICATED");
        rejects(new COM001_02AuthHeaderInput(List.of(bearer), List.of(sub), List.of(settings.userIssuer()),
                List.of("admin"), List.of("access")), USER, "UNAUTHENTICATED");
        rejects(new COM001_02AuthHeaderInput(List.of(bearer), List.of(sub), List.of(settings.userIssuer() + "/"),
                List.of("web"), List.of("access")), USER, "UNAUTHENTICATED");
    }

    @Test
    void refusesHeadersWhenGatewayIsNotTrusted() {
        var disabled = new COM001_02AuthenticatedActorResolver(new COM001_02GatewayProperties(false,
                settings.userIssuer(), settings.adminIssuer(), settings.userClientIds(), settings.adminClientIds(), 16384));
        var error = assertThrows(COM001_08ApiException.class,
                () -> disabled.resolve(member(List.of(bearer), List.of(sub)), USER));
        assertEquals("INTERNAL_ERROR", error.getMessage());
    }
}
