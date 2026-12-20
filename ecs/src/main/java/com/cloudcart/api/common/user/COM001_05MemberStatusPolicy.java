package com.cloudcart.api.common.user;

import com.cloudcart.api.common.exception.COM001_08ApiException;
import static com.cloudcart.api.common.exception.COM001_08ApiException.COM001_08ErrorCode.*;
import org.springframework.stereotype.Component;

/**
 * 会員機能の利用可否を判定する。<br>
 * 検索済みの状態だけを参照し、再照会や状態変更は行わない。
 */
@Component
public final class COM001_05MemberStatusPolicy {
    /**
     * 有効な会員だけを通過させる。<br>
     * 未登録の扱いは呼び出し元が決定する。
     *
     * @param user 検索済みの会員
     * @throws IllegalArgumentException 会員が渡されていない場合
     * @throws IllegalStateException 状態が未定義の場合
     * @throws COM001_08ApiException 無効または準備中の場合
     */
    public void checkUsable(COM001_04UserRecord user) {
        if (user == null) {
            throw new IllegalArgumentException("会員が未指定です");
        }
        // 表記を補正して未定義の状態を有効と判定しない。
        switch (user.status()) {
            case "ACTIVE" -> {}
            case "DISABLED" -> throw new COM001_08ApiException(ACCOUNT_DISABLED, null);
            case "PENDING" -> throw new COM001_08ApiException(MEMBER_NOT_READY, null);
            case null, default -> throw new IllegalStateException("未定義の会員状態です");
        }
    }
}
