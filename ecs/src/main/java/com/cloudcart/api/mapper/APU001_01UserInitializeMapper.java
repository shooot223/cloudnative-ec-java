package com.cloudcart.api.mapper;

import com.cloudcart.api.common.user.COM001_04UserRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 会員初期化の登録SQLを実行する。<br>
 * 登録後の再検索は共通会員検索に委ねる。
 */
@Mapper
public interface APU001_01UserInitializeMapper {
    /**
     * 今回の登録トランザクションだけに待機上限を設定する。<br>
     * PostgreSQLのset_configでローカル設定を適用する。
     *
     * @param lock ロック待機上限（単位付き）
     * @param statement SQL実行上限（単位付き）
     */
    void setLocalTimeouts(@Param("lock") String lock, @Param("statement") String statement);

    /**
     * 本人確認済みの会員を登録する。<br>
     * 同一subの既存行は変更しない。
     *
     * @param sub 会員の本人識別子
     * @param name 検証済み氏名
     * @param email 確認済みメールアドレス
     * @return 登録行。同一subの競合時はnull
     */
    COM001_04UserRecord insert(@Param("sub") String sub, @Param("name") String name, @Param("email") String email);
}
