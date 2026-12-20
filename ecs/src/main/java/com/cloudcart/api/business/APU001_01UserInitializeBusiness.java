package com.cloudcart.api.business;

import static com.cloudcart.api.common.exception.COM001_08ApiException.COM001_08ErrorCode.*;

import com.cloudcart.api.common.cognito.COM001_06CognitoUserClient;
import com.cloudcart.api.common.exception.COM001_08ApiException;
import com.cloudcart.api.common.exception.COM001_08ApiException.COM001_08ErrorCode;
import com.cloudcart.api.common.exception.COM001_08RolledBackException;
import com.cloudcart.api.common.logging.COM001_09ApplicationLogWriter;
import com.cloudcart.api.common.logging.COM001_09ApplicationLogWriter.COM001_09DbStatus;
import com.cloudcart.api.common.logging.COM001_09ApplicationLogWriter.COM001_09Event;
import com.cloudcart.api.common.logging.COM001_09ApplicationLogWriter.COM001_09EventType;
import com.cloudcart.api.common.logging.COM001_09ApplicationLogWriter.COM001_09Outcome;
import com.cloudcart.api.common.user.COM001_04UserQueryService;
import com.cloudcart.api.common.user.COM001_04UserRecord;
import com.cloudcart.api.common.user.COM001_05MemberStatusPolicy;
import com.cloudcart.api.dto.request.APU001_01UserInitializeCommand;
import com.cloudcart.api.dto.response.APU001_01UserInitializeResponse;
import com.cloudcart.api.dto.response.APU001_01UserInitializeResponse.APU001_01User;
import com.cloudcart.api.mapper.APU001_01UserInitializeMapper;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.postgresql.util.PSQLException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 会員の初期化と本人情報の取得を行う。<br>
 * 未登録の本人だけをCognitoの確認済み属性から登録し、既存行は更新しない。
 */
@Service
public final class APU001_01UserInitializeBusiness {
    private final COM001_04UserQueryService users;
    private final COM001_05MemberStatusPolicy status;
    private final COM001_06CognitoUserClient cognito;
    private final COM001_09ApplicationLogWriter logs;
    private final APU001_01UserInitializeMapper mapper;
    private final Validator validator;
    private final TransactionTemplate registration;
    private final String lockTimeout;
    private final String statementTimeout;
    private final String emailConstraint;

    APU001_01UserInitializeBusiness(COM001_04UserQueryService users, COM001_05MemberStatusPolicy status,
            COM001_06CognitoUserClient cognito, COM001_09ApplicationLogWriter logs,
            APU001_01UserInitializeMapper mapper, Validator validator, PlatformTransactionManager manager,
            @Value("${app.user.lock-seconds}") int lockSeconds,
            @Value("${app.user.statement-seconds}") int statementSeconds,
            @Value("${app.user.transaction-seconds}") int transactionSeconds,
            @Value("${app.user.email-constraint}") String emailConstraint) {
        this.users = users;
        this.status = status;
        this.cognito = cognito;
        this.logs = logs;
        this.mapper = mapper;
        this.validator = validator;
        if (lockSeconds < 1 || statementSeconds < 1 || transactionSeconds < 1 || emailConstraint.isBlank()) {
            throw new IllegalArgumentException("会員登録の待機上限または制約名が不正です");
        }
        this.emailConstraint = emailConstraint;
        lockTimeout = lockSeconds + "s";
        statementTimeout = statementSeconds + "s";
        registration = new TransactionTemplate(manager);
        registration.setName("USER_INITIALIZE");
        registration.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        registration.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        registration.setTimeout(transactionSeconds);
    }

    /**
     * 認証済みの本人に対応する会員情報を取得する。<br>
     * 未登録の場合は登録トランザクションの完了を確認してから正常結果を作成する。
     *
     * @param command 共通受付から引き継いだ本人と入力
     * @return 初期化完了状態と本人の会員情報
     * @throws COM001_08ApiException 要求・会員状態・本人属性が不正、または外部連携に失敗した場合
     * @throws COM001_08RolledBackException 登録を取り消し、本人情報を確定できなかった場合
     */
    public APU001_01UserInitializeResponse initialize(APU001_01UserInitializeCommand command) {
        // 会員情報をリクエストから受け取らず、本文なしと空オブジェクトだけを許可する。
        if (!command.query().isEmpty() || command.bodyPresent()
                && (command.body() == null || !command.body().isObject() || !command.body().isEmpty())) {
            throw new COM001_08ApiException(INVALID_REQUEST, null);
        }

        // 既存会員はDB値を維持し、初回のみ登録トランザクションの外で本人属性を取得する。
        String sub = command.sub();
        var user = users.findBySub(sub).map(row -> checked(row, sub))
                .orElseGet(() -> register(sub, fetchProfile(command)));
        return new APU001_01UserInitializeResponse("READY",
                new APU001_01User(user.id().toString(), user.name(), user.email()));
    }

    /**
     * 登録済み会員の状態と整合性を確認する。<br>
     * 検証用に整形した氏名・メールを公開値に上書きしない。
     *
     * @param row DB取得行
     * @param sub 検証済みの本人識別子
     * @return 検証済みの元の行
     */
    private COM001_04UserRecord checked(COM001_04UserRecord row, String sub) {
        status.checkUsable(row);
        if (row.id() == null || row.id() < 1 || !sub.equals(row.cognitoSub())) {
            throw new COM001_08ApiException(INTERNAL_ERROR, null);
        }
        validateProfile(row.name(), row.email(), INTERNAL_ERROR);
        return row;
    }

    /**
     * 照会した4属性を検証する。<br>
     * 重複や欠損を確認した後、本人一致、氏名・メール、確認済みフラグの順で判定する。
     *
     * @param command 受付済みの本人情報
     * @return 新規登録用の氏名とメール
     */
    private APU001_01Profile fetchProfile(APU001_01UserInitializeCommand command) {
        var values = new HashMap<String, String>();
        for (var attr : cognito.getUser(command.accessToken()).attributes()) {
            if (attr.value() == null || values.putIfAbsent(attr.name(), attr.value()) != null) {
                throw new COM001_08ApiException(MEMBER_PROFILE_INVALID, null);
            }
        }
        String sub = values.get("sub");
        if (values.size() != 4 || !within(sub, 128)) {
            throw new COM001_08ApiException(MEMBER_PROFILE_INVALID, null);
        }
        // subは整形せず完全一致で確認する。
        if (!command.sub().equals(sub)) {
            throw new COM001_08ApiException(IDENTITY_MISMATCH, null);
        }
        var profile = validateProfile(values.get("name"), values.get("email"), MEMBER_PROFILE_INVALID);
        return switch (values.get("email_verified")) {
            case "true" -> profile;
            case "false" -> throw new COM001_08ApiException(EMAIL_CONFIRMATION_REQUIRED, null);
            default -> throw new COM001_08ApiException(MEMBER_PROFILE_INVALID, null);
        };
    }

    /**
     * 検証用の会員属性。<br>
     * 前後空白を除いた値に対してBean Validationを実行する。
     *
     * @param name 氏名
     * @param email メールアドレス
     */
    private record APU001_01Profile(@NotBlank String name, @NotBlank @Email String email) {}

    /**
     * 属性値をDBと同じ文字数単位で検証する。<br>
     * 登録元と既存DBの不備を異なるエラーに分類する。
     *
     * @param name 氏名
     * @param email メールアドレス
     * @param error 取得元に対応するエラーコード
     * @return 整形済み属性
     */
    private APU001_01Profile validateProfile(String name, String email, COM001_08ErrorCode error) {
        if (name == null || email == null) {
            throw new COM001_08ApiException(error, null);
        }
        var profile = new APU001_01Profile(name.strip(), email.strip());
        if (!within(profile.name(), 50) || !within(profile.email(), 254) || !validator.validate(profile).isEmpty()) {
            throw new COM001_08ApiException(error, null);
        }
        return profile;
    }

    /**
     * DBの文字数上限を確認する。<br>
     * 補助文字も1文字として扱い、切り詰めは行わない。
     *
     * @param value 対象の文字列
     * @param max 許容する最大コードポイント数
     * @return 1文字以上かつ上限以内の場合はtrue
     */
    private static boolean within(String value, int max) {
        return value != null && !value.isEmpty() && value.codePointCount(0, value.length()) <= max;
    }

    /**
     * 会員登録と競合時の再検索を一つのトランザクションで行う。<br>
     * メール制約違反時に限り、ロールバック確認後に別の照会を行う。
     *
     * @param sub 本人識別子
     * @param profile 確認済みの氏名とメール
     * @return 確定済み会員
     */
    private COM001_04UserRecord register(String sub, APU001_01Profile profile) {
        var completion = new APU001_01Completion();
        COM001_04UserRecord result;
        try {
            result = registration.execute(tx -> {
                TransactionSynchronizationManager.registerSynchronization(completion);
                mapper.setLocalTimeouts(lockTimeout, statementTimeout);
                var row = mapper.insert(sub, profile.name(), profile.email());
                if (row == null) {
                    // 先行登録のコミットが見えるよう、別のSELECTで本人だけを再検索する。
                    return checked(users.findBySub(sub).orElseThrow(
                            () -> new COM001_08ApiException(SERVICE_UNAVAILABLE, null)), sub);
                }
                if (!"ACTIVE".equals(row.status()) || !profile.name().equals(row.name())
                        || !profile.email().equals(row.email())) {
                    throw new COM001_08ApiException(INTERNAL_ERROR, null);
                }
                return checked(row, sub);
            });
        } catch (RuntimeException failure) {
            recordCompletion(completion.state);
            if (completion.state != COM001_09DbStatus.ROLLED_BACK) {
                throw new COM001_08ApiException(SERVICE_UNAVAILABLE, failure);
            }
            if (isEmailConflict(failure)) {
                return recoverBySub(sub, failure);
            }
            throw new COM001_08RolledBackException(failure);
        }
        // INSERTの成功だけでは正常応答を確定しない。
        recordCompletion(completion.state);
        if (completion.state != COM001_09DbStatus.COMMITTED) {
            throw new COM001_08ApiException(SERVICE_UNAVAILABLE, null);
        }
        return result;
    }

    /**
     * 一意制約違反の対象を確認する。<br>
     * 例外メッセージを解析せずPostgreSQLの診断項目を使用する。
     *
     * @param failure 登録失敗の原因
     * @return usersのメール一意制約に違反した場合はtrue
     */
    private boolean isEmailConflict(RuntimeException failure) {
        return NestedExceptionUtils.getMostSpecificCause(failure) instanceof PSQLException pg
                && "23505".equals(pg.getSQLState()) && pg.getServerErrorMessage() != null
                && "users".equals(pg.getServerErrorMessage().getTable())
                && emailConstraint.equals(pg.getServerErrorMessage().getConstraint());
    }

    /**
     * メール競合後に本人の会員情報だけを再確認する。<br>
     * 別の会員をメールアドレスで検索・関連付けしない。
     *
     * @param sub 本人識別子
     * @param conflict ロールバック済みの登録例外
     * @return 同一の本人として先行登録された会員
     */
    private COM001_04UserRecord recoverBySub(String sub, RuntimeException conflict) {
        Optional<COM001_04UserRecord> winner;
        try {
            winner = users.findBySub(sub);
        } catch (RuntimeException failure) {
            throw new COM001_08RolledBackException(new COM001_08ApiException(SERVICE_UNAVAILABLE, failure));
        }
        try {
            return checked(winner.orElseThrow(() -> new COM001_08ApiException(MEMBER_CONFLICT, conflict)), sub);
        } catch (RuntimeException failure) {
            throw new COM001_08RolledBackException(failure);
        }
    }

    /**
     * 会員登録の確定状況を記録する。<br>
     * 業務上の成否は共通例外処理の分類に委ね、会員属性は出力しない。
     *
     * @param state トランザクションの完了通知で確認した状態
     */
    private void recordCompletion(COM001_09DbStatus state) {
        var outcome = state == COM001_09DbStatus.COMMITTED ? COM001_09Outcome.SUCCESS : COM001_09Outcome.UNKNOWN;
        logs.write(new COM001_09Event(COM001_09EventType.PROCESS, "APU001_01", "4.8", null,
                outcome, null, state, Map.of("transactionName", registration.getName()), null, null, null));
    }

    /**
     * トランザクションごとの完了通知を保持する。<br>
     * 通知を受け取れない場合は確定結果を推測しない。
     */
    private static final class APU001_01Completion implements TransactionSynchronization {
        private COM001_09DbStatus state = COM001_09DbStatus.UNKNOWN;

        @Override
        public void afterCompletion(int status) {
            state = switch (status) {
                case STATUS_COMMITTED -> COM001_09DbStatus.COMMITTED;
                case STATUS_ROLLED_BACK -> COM001_09DbStatus.ROLLED_BACK;
                default -> COM001_09DbStatus.UNKNOWN;
            };
        }
    }
}
