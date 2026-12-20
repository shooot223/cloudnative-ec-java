package com.cloudcart.api.common.cognito;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;
import java.util.List;
import com.cloudcart.api.common.exception.COM001_08ApiException;
import software.amazon.awssdk.services.cognitoidentityprovider.CognitoIdentityProviderClient;
import software.amazon.awssdk.services.cognitoidentityprovider.model.*;

/**
 * COM001_06 の共通部品を検証する。<br>
 * UT仕様書の各ケースをテストIDで識別する。
 */
class COM001_06CognitoUserClientTest {
    private final CognitoIdentityProviderClient sdk = mock(CognitoIdentityProviderClient.class);
    private final COM001_06CognitoUserClient client = new COM001_06CognitoUserClient(sdk);
    private final GetUserRequest request = GetUserRequest.builder().accessToken("a.b.c").build();

    private AttributeType attr(String name, String value) {
        return AttributeType.builder().name(name).value(value).build();
    }

    @Test
    @DisplayName("COM001_06_01_000 対象属性だけ返す")
    void keepsOnlyRegistrationAttributes() {
        when(sdk.getUser(request)).thenReturn(GetUserResponse.builder().userAttributes(
                attr("sub", "A"), attr("name", "山田"), attr("email", null),
                attr("email_verified", "false"), attr("locale", "ja")).build());
        var result = client.getUser("a.b.c").attributes();
        assertEquals(List.of("sub", "name", "email", "email_verified"), result.stream().map(a -> a.name()).toList());
        assertNull(result.get(2).value());
        assertEquals("false", result.getLast().value());
        assertThrows(java.lang.UnsupportedOperationException.class, result::clear);
    }

    @Test
    @DisplayName("COM001_06_01_001 同名属性を保持")
    void preservesDuplicates() {
        when(sdk.getUser(request)).thenReturn(GetUserResponse.builder().userAttributes(
                attr("name", "山田"), attr("name", "佐藤")).build());
        assertEquals(List.of("山田", "佐藤"), client.getUser("a.b.c").attributes().stream().map(a -> a.value()).toList());
    }

    @Test
    @DisplayName("COM001_06_02_000 認証拒否")
    void rejectsExpiredTokenOnce() {
        var cause = NotAuthorizedException.builder().build();
        when(sdk.getUser(request)).thenThrow(cause);
        var error = assertThrows(COM001_08ApiException.class, () -> client.getUser("a.b.c"));
        assertSame(cause, error.getCause());
        assertEquals("UNAUTHENTICATED", error.getMessage());
        verify(sdk).getUser(request);
    }

    @Test
    @DisplayName("COM001_06_02_001 空の引数")
    void neverSendsBlankToken() {
        assertThrows(IllegalArgumentException.class, () -> client.getUser(" "));
        verifyNoInteractions(sdk);
    }

    @Test
    void mapsServiceErrors() {
        when(sdk.getUser(request)).thenThrow(TooManyRequestsException.builder().build())
                .thenThrow(InternalErrorException.builder().build()).thenThrow(ForbiddenException.builder().build())
                .thenThrow(UserNotConfirmedException.builder().build());
        for (String code : List.of("RATE_LIMIT_EXCEEDED", "COGNITO_UNAVAILABLE", "INTERNAL_ERROR", "EMAIL_CONFIRMATION_REQUIRED")) {
            assertEquals(code, assertThrows(COM001_08ApiException.class, () -> client.getUser("a.b.c")).getMessage());
        }
    }
}
