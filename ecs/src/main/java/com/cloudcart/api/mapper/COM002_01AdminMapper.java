package com.cloudcart.api.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 管理者の登録情報を取得する。<br>
 * 利用状態・ロールの判定前に本人の行だけを照会する。
 */
@Mapper
public interface COM002_01AdminMapper {
    /**
     * 管理者検索の結果を保持する。<br>
     * ロールと状態は権限確認の内部でだけ使用する。
     *
     * @param id 管理者ID
     * @param displayName 表示名
     * @param role ロール
     * @param status 利用状態
     */
    record COM002_01AdminRecord(Long id, String displayName, String role, String status) {}

    /**
     * 管理者プールのsubに完全一致する行を取得する。<br>
     * 複数行はデータ不整合として例外を伝播する。
     *
     * @param subject 検証済みsub
     * @return 管理者情報。未登録時はnull
     */
    COM002_01AdminRecord selectBySub(@Param("subject") String subject);
}
