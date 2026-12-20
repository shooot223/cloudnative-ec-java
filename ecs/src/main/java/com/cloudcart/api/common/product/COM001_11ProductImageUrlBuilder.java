package com.cloudcart.api.common.product;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 商品画像の配信URLを組み立てる。<br>
 * 配信元は起動時に固定し、S3への問い合わせは行わない。
 */
@Component
public final class COM001_11ProductImageUrlBuilder {
    private final URI base;

    COM001_11ProductImageUrlBuilder(@Value("${app.product-image-base-url}") String origin) {
        var uri = URI.create(origin);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getRawUserInfo() != null
                || uri.getRawQuery() != null || uri.getRawFragment() != null || uri.getRawAuthority().endsWith(":")
                || (uri.getPort() != -1 && uri.getPort() != 443)
                || !(uri.getRawPath().isEmpty() || uri.getRawPath().equals("/"))) {
            throw new IllegalArgumentException("商品画像の配信元が不正です");
        }
        base = uri.resolve("/");
    }

    /**
     * 生のS3キーをUTF-8のパスに変換する。<br>
     * 区切り以外の予約記号は再解釈せずパーセント表記に変換する。
     *
     * @param imageS3Key DBから取得した画像キー
     * @return HTTPS配信URL。未登録または不正なキーはnull
     */
    public String build(String imageS3Key) {
        if (imageS3Key == null || !imageS3Key.startsWith("product-images/")
                || imageS3Key.codePointCount(0, imageS3Key.length()) > 512 || imageS3Key.contains("\\")
                || imageS3Key.codePoints().anyMatch(Character::isISOControl)
                || !StandardCharsets.UTF_8.newEncoder().canEncode(imageS3Key)) {
            return null;
        }
        for (String part : imageS3Key.split("/", -1)) {
            if (part.isEmpty() || part.equals(".") || part.equals("..")) {
                return null;
            }
        }
        byte[] bytes = imageS3Key.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > 1024) {
            return null;
        }

        // 既に含まれる%も生のキーの一部として符号化する。
        var url = new StringBuilder(base.toASCIIString());
        var hex = HexFormat.of().withUpperCase();
        for (byte b : bytes) {
            int c = Byte.toUnsignedInt(b);
            if (c < 128 && (Character.isLetterOrDigit(c) || "-._~/".indexOf(c) >= 0)) {
                url.append((char) c);
            } else {
                url.append('%').append(hex.toHexDigits(b));
            }
        }
        var result = URI.create(url.toString());
        if (!base.getRawAuthority().equals(result.getRawAuthority()) || !base.getScheme().equals(result.getScheme())
                || result.getRawQuery() != null || result.getRawFragment() != null) {
            throw new IllegalStateException("商品画像の配信先が一致しません");
        }
        return result.toASCIIString();
    }
}
