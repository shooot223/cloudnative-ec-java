package com.cloudcart.api.common.user;

import com.cloudcart.api.mapper.COM001_04UserMapper;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * 検証済みの会員subから会員情報を検索する。<br>
 * 未登録と検索失敗を区別し、登録や利用可否の判断は呼び出し元に委ねる。
 */
@Service
public final class COM001_04UserQueryService {
    private final COM001_04UserMapper mapper;

    /**
     * 会員検索に使用するMapperを設定する。<br>
     * トランザクションの開始・終了は呼び出し元が管理する。
     *
     * @param mapper 会員検索用Mapper
     */
    public COM001_04UserQueryService(COM001_04UserMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * 本人識別子が完全一致する会員を検索する。<br>
     * 登録済みの場合は必須項目と本人識別子を確認し、取得した値をそのまま返す。
     *
     * @param sub 共通認証で確認した会員プールの本人識別子
     * @return 一致した会員。検索結果が0件の場合のみ空
     * @throws IllegalArgumentException subがnull、空白のみ、または128文字を超える場合
     * @throws IllegalStateException 取得項目の欠落または本人識別子の不一致がある場合
     * @throws org.springframework.dao.DataAccessException DB障害または複数行取得の場合
     */
    public Optional<COM001_04UserRecord> findBySub(String sub) {
        // 内部引数の誤りを未登録として扱うと、不要な会員登録につながる。
        if (sub == null || sub.isBlank() || sub.codePointCount(0, sub.length()) > 128) {
            throw new IllegalArgumentException("会員の本人識別子が不正です");
        }

        // 検索失敗は呼び出し元へ伝播し、0件だけを未登録として返す。
        var user = mapper.selectBySub(sub);
        if (user == null) {
            return Optional.empty();
        }

        // 状態の意味は後続で判定するため、ここでは取得結果の整合性だけを確認する。
        if (user.id() == null || !sub.equals(user.cognitoSub()) || user.name() == null
                || user.email() == null || user.status() == null) {
            throw new IllegalStateException("会員検索結果に不整合があります");
        }
        return Optional.of(user);
    }
}
