package com.cloudcart.api.mapper;

import com.cloudcart.api.common.user.COM001_04UserRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 会員プールの本人識別子で会員を検索する。<br>
 * 呼び出し元のトランザクションで、会員状態を問わず完全一致する行を取得する。
 */
@Mapper
public interface COM001_04UserMapper {
    /**
     * 同一の本人識別子を持つ会員を取得する。<br>
     * 登録競合後も最新の検索結果を得るため、以前の検索結果を再利用しない。
     *
     * @param sub 検証済みの会員プールの本人識別子
     * @return 一致した会員。未登録の場合は {@code null}
     * @throws org.springframework.dao.DataAccessException DB障害または複数行取得の場合
     */
    COM001_04UserRecord selectBySub(@Param("sub") String sub);
}
