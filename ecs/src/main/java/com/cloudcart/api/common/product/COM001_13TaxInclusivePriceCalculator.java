package com.cloudcart.api.common.product;

import com.cloudcart.api.common.exception.COM001_08ApiException;
import static com.cloudcart.api.common.exception.COM001_08ApiException.COM001_08ErrorCode.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.stereotype.Component;

/**
 * 商品の税込単価を計算する。<br>
 * 金額と税率は十進数として扱い、税額の段階では丸めない。
 */
@Component
public final class COM001_13TaxInclusivePriceCalculator {
    /**
     * 税込単価を円単位に四捨五入する。<br>
     * 入力範囲と丸め後の整数範囲を確認する。
     *
     * @param priceExcludingTax 税抜単価（円）
     * @param taxRate 税率（パーセント）
     * @return 税込単価（円）
     * @throws COM001_08ApiException 入力が欠落または範囲外、税込額が整数上限を超える場合
     */
    public int calculate(Integer priceExcludingTax, Integer taxRate) {
        if (priceExcludingTax == null || priceExcludingTax < 1 || priceExcludingTax > 9_999_999
                || taxRate == null || taxRate < 0 || taxRate > Short.MAX_VALUE) {
            throw new COM001_08ApiException(VALIDATION_ERROR, null);
        }
        // 整数に変換する前に、丸めた税込単価が保存可能か確認する。
        var rate = BigDecimal.valueOf(taxRate, 2);
        var price = BigDecimal.valueOf(priceExcludingTax).multiply(BigDecimal.ONE.add(rate))
                .setScale(0, RoundingMode.HALF_UP);
        if (price.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) > 0) {
            throw new COM001_08ApiException(VALIDATION_ERROR, null);
        }
        return price.intValueExact();
    }
}
