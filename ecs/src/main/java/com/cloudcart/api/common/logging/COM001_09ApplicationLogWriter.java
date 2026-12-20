package com.cloudcart.api.common.logging;

import com.cloudcart.api.common.context.COM001_01RequestContext;
import java.time.Instant;
import java.util.LinkedHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** 受付で発生した障害を、要求内容や例外本文を含めずに記録する。 */
@Component
public class COM001_09ApplicationLogWriter {
    /** 1行JSON専用の出力先。 */
    private static final Logger LOG = LoggerFactory.getLogger("com.cloudcart.api.ApiLog");
    private final JsonMapper json = JsonMapper.builder().build();

    /**
     * 発生位置と追跡IDを記録し、後続処理のDB確定状況を維持する。
     * @param context 生成済みの追跡情報。採番前の失敗時はnull
     * @param step 設計書上の処理番号
     * @param code 公開エラーコード。応答確定後はnull
     */
    public void recordFailure(COM001_01RequestContext context, String step, String code) {
        // ログに出せる項目を限定し、MDC全体や例外オブジェクトは渡さない。
        var event = new LinkedHashMap<String, Object>();
        event.put("timestamp", Instant.now().toString());
        event.put("eventType", "ERROR");
        event.put("functionId", "COM001_01");
        event.put("step", step);
        event.put("requestId", context == null ? "unavailable" : context.requestId());
        event.put("dbStatus", switch (MDC.get("dbStatus")) {
            case "COMMITTED", "ROLLED_BACK", "READ_ONLY", "NOT_APPLICABLE" -> MDC.get("dbStatus");
            case null, default -> "UNKNOWN";
        });
        if (code != null) {
            event.put("errorCode", code);
        }
        boolean system = code == null || "INTERNAL_ERROR".equals(code) || "SERVICE_UNAVAILABLE".equals(code);
        event.put("outcome", system ? "SYSTEM_ERROR" : "BUSINESS_ERROR");
        (system ? LOG.atError() : LOG.atWarn()).log(json.writeValueAsString(event));
    }
}
