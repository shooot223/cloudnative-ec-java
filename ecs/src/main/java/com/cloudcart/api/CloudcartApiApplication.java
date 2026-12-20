package com.cloudcart.api;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** CloudCartのECS APIを起動する。 */
@SpringBootApplication
public class CloudcartApiApplication {
    /**
     * ServletコンテナとAPIの共通部品を初期化する。
     * @param args 起動引数
     */
    public static void main(String[] args) {
        SpringApplication.run(CloudcartApiApplication.class, args);
    }
}
