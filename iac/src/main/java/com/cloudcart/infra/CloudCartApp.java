package com.cloudcart.infra;

import software.amazon.awscdk.App;
import software.amazon.awscdk.StackProps;

/**
 * CloudCartのAWSインフラを定義するCDKアプリのエントリーポイント。
 */
public class CloudCartApp {

    public static void main(String[] args) {
        App app = new App();

        // スタックで使う共通設定を、一度だけ作成する。
        StackProps props = StackProps.builder().build();

        // このアプリで管理するストレージ用Stackを登録する。
        new CloudCartStorageStack(app, "CloudCartStorageStack", props);

        // CloudFrontのデプロイスタックを登録する。
        new CloudCartDeliveryStack(app, "CloudCartDeliveryStack", props);

        // Javaで定義した構成からCloudFormationテンプレートを生成する。
        app.synth();
    }
}