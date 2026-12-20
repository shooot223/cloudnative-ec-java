package com.cloudcart.api.common.product;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import com.cloudcart.api.common.exception.COM001_08ApiException;

/**
 * COM001_13 の共通部品を検証する。<br>
 * UT仕様書の各ケースをテストIDで識別する。
 */
class COM001_13TaxInclusivePriceCalculatorTest {
    private final COM001_13TaxInclusivePriceCalculator calculator = new COM001_13TaxInclusivePriceCalculator();

    @Test
    @DisplayName("COM001_13_01_000 端数0.4円")
    void roundsDown() {
        assertEquals(114, calculator.calculate(104, 10));
    }

    @Test
    @DisplayName("COM001_13_01_001 端数0.5円")
    void roundsUp() {
        assertEquals(116, calculator.calculate(105, 10));
    }

    @Test
    @DisplayName("COM001_13_01_002 税率0")
    void acceptsZeroRate() {
        assertEquals(1, calculator.calculate(1, 0));
        assertEquals(9_999_999, calculator.calculate(9_999_999, 0));
    }

    @Test
    @DisplayName("COM001_13_02_000 計算結果がint上限超過")
    void rejectsOverflow() {
        assertEquals("VALIDATION_ERROR", assertThrows(COM001_08ApiException.class,
                () -> calculator.calculate(9_999_999, 32767)).getMessage());
    }

    @Test
    @DisplayName("COM001_13_02_001 税抜の下限未満")
    void rejectsInvalidInput() {
        for (Integer price : new Integer[]{0, -1, null, 10_000_000}) {
            assertEquals("VALIDATION_ERROR", assertThrows(COM001_08ApiException.class,
                    () -> calculator.calculate(price, 10)).getMessage());
        }
        for (Integer rate : new Integer[]{-1, 32768, null}) {
            assertThrows(COM001_08ApiException.class, () -> calculator.calculate(1, rate));
        }
    }
}
