package com.cloudcart.api.common.admin;

import com.cloudcart.api.common.exception.COM001_08ApiException;
import static com.cloudcart.api.common.exception.COM001_08ApiException.COM001_08ErrorCode.*;
import com.cloudcart.api.common.auth.COM001_02AuthenticatedActor;
import com.cloudcart.api.common.auth.COM001_02ExpectedActor;
import com.cloudcart.api.mapper.COM002_01AdminMapper;
import org.springframework.stereotype.Service;

/**
 * 管理者の利用権限を確認する。<br>
 * 管理者プールの認証後、業務データにアクセスする前に呼び出す。
 */
@Service
public final class COM002_01AdminAccessService {
    private final COM002_01AdminMapper mapper;

    COM002_01AdminAccessService(COM002_01AdminMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * 操作主体の特定に必要な項目を返す。<br>
     * 表示名の妥当性は表示を行うAPIで確認する。
     *
     * @param adminId 管理者ID
     * @param displayName 表示名。未設定時はnull
     */
    public record COM002_01AuthorizedAdmin(Long adminId, String displayName) {}

    /**
     * 有効なマスター管理者であることを確認する。<br>
     * 未登録・利用停止・ロール不一致を同じ公開エラーで拒否し、DB例外は伝播する。
     *
     * @param actor 認証済みの管理者主体
     * @return 操作可能な管理者
     * @throws COM001_08ApiException 主体やIDが不正、または権限がない場合
     */
    public COM002_01AuthorizedAdmin requireActiveAdmin(COM001_02AuthenticatedActor actor) {
        // 会員の識別子では管理者テーブルを照会しない。
        if (actor == null || actor.actorType() != COM001_02ExpectedActor.ADMIN
                || actor.subject() == null || actor.subject().isBlank()) {
            throw new COM001_08ApiException(INTERNAL_ERROR, null);
        }
        var row = mapper.selectBySub(actor.subject());
        if (row == null || !"ACTIVE".equals(row.status()) || !"MASTER_ADMIN".equals(row.role())) {
            throw new COM001_08ApiException(FORBIDDEN, null);
        }
        if (row.id() == null || row.id() < 1) {
            throw new COM001_08ApiException(INTERNAL_ERROR, null);
        }
        return new COM002_01AuthorizedAdmin(row.id(), row.displayName());
    }
}
