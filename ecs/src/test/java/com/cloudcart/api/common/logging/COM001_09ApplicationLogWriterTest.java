package com.cloudcart.api.common.logging;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import static com.cloudcart.api.common.logging.COM001_09ApplicationLogWriter.*;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.ArrayList;
import java.util.Map;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

/**
 * COM001_09 の共通部品を検証する。<br>
 * UT仕様書の各ケースをテストIDで識別する。
 */
class COM001_09ApplicationLogWriterTest {
    @Test
    @DisplayName("COM001_09_01_000 構造化ログ")
    void writesOneJsonLine() {
        var logger = (Logger) LoggerFactory.getLogger("com.cloudcart.api.ApiLog");
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            var writer = new COM001_09ApplicationLogWriter("api", "test", 60000);
            writer.write(new COM001_09Event(COM001_09EventType.REQUEST_START, "APU001_01", null, "req-001",
                    null, null, null, null, null, null, null));
            assertEquals(1, appender.list.size());
            var entry = appender.list.getFirst();
            assertEquals("INFO", entry.getLevel().toString());
            assertEquals(1, entry.getFormattedMessage().lines().count());
            var node = JsonMapper.builder().build().readTree(entry.getFormattedMessage());
            assertEquals("req-001", node.get("requestId").asString());
            assertEquals("IN_PROGRESS", node.get("outcome").asString());
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    @DisplayName("COM001_09_02_000 秘匿値入りの例外")
    void omitsSensitiveValues() {
        var lines = new ArrayList<String>();
        var writer = new COM001_09ApplicationLogWriter("api", "test", 60000, (level, line) -> lines.add(line));
        writer.write(new COM001_09Event(COM001_09EventType.ERROR, "APU001_01", "3.4", "req-001",
                COM001_09Outcome.SYSTEM_ERROR, null, null, Map.of("operationId", "user@example.com"),
                null, null, new RuntimeException("user@example.com Bearer abc.def.ghi")));
        assertEquals(1, lines.size());
        assertFalse(lines.getFirst().contains("example.com"));
        assertFalse(lines.getFirst().contains("Bearer"));
        assertFalse(lines.getFirst().contains("abc.def.ghi"));
        assertTrue(lines.getFirst().contains("RuntimeException"));
    }

    @Test
    @DisplayName("COM001_09_02_001 ログ出力失敗")
    void isolatesOutputFailure() {
        var writer = new COM001_09ApplicationLogWriter("api", "test", 60000, (level, line) -> {
            throw new IllegalStateException();
        });
        assertDoesNotThrow(() -> writer.write(new COM001_09Event(COM001_09EventType.PROCESS, "APU001_01",
                null, "req-001", COM001_09Outcome.SUCCESS, null, null, null, null, null, null)));
    }

    @Test
    void distinguishesMissingAndMismatchedContext() {
        var lines = new ArrayList<String>();
        var writer = new COM001_09ApplicationLogWriter("api", "test", 60000, (level, line) -> lines.add(line));
        try (var ignored = org.slf4j.MDC.putCloseable("requestId", "req-002")) {
            writer.request("req-001", null, null, null, null);
        }
        writer.request(null, null, null, null, null);
        var json = JsonMapper.builder().build();
        assertTrue(json.readTree(lines.getFirst()).get("contextMismatch").asBoolean());
        assertFalse(lines.getFirst().contains("req-002"));
        assertTrue(json.readTree(lines.getLast()).get("contextMissing").asBoolean());
        assertTrue(json.readTree(lines.getLast()).get("requestId").isNull());
    }
}
