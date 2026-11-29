package com.cloudcart.infra;

import java.util.List;

import software.amazon.awscdk.CfnTag;
import software.amazon.awscdk.RemovalPolicy;
import software.amazon.awscdk.Stack;
import software.amazon.awscdk.StackProps;
import software.amazon.awscdk.services.cloudfront.CfnDistribution;
import software.amazon.awscdk.services.cloudfront.CfnDistribution.DefaultCacheBehaviorProperty;
import software.amazon.awscdk.services.cloudfront.CfnDistribution.DistributionConfigProperty;
import software.amazon.awscdk.services.cloudfront.CfnDistribution.FunctionAssociationProperty;
import software.amazon.awscdk.services.cloudfront.CfnDistribution.GeoRestrictionProperty;
import software.amazon.awscdk.services.cloudfront.CfnDistribution.GrpcConfigProperty;
import software.amazon.awscdk.services.cloudfront.CfnDistribution.OriginProperty;
import software.amazon.awscdk.services.cloudfront.CfnDistribution.OriginShieldProperty;
import software.amazon.awscdk.services.cloudfront.CfnDistribution.RestrictionsProperty;
import software.amazon.awscdk.services.cloudfront.CfnDistribution.S3OriginConfigProperty;
import software.amazon.awscdk.services.cloudfront.CfnDistribution.ViewerCertificateProperty;
import software.constructs.Construct;

/**
 * CloudCartの静的サイトを配信する既存のCloudFrontディストリビューションを管理する。
 *
 * <p>
 * 初回は {@code cdk import} で既存の配信をこのスタックに対応付ける。
 * S3バケット、OAC、証明書、Web ACL、URL書き換え関数は既存のものを参照する。
 */
public final class CloudCartDeliveryStack extends Stack {

    /** 利用者がブラウザでアクセスする公開ホスト名。CloudFrontの代替ドメイン名に設定する。 */
    private static final String SITE_DOMAIN = "cloudcart-lab.click";

    /** CloudFrontが静的ファイルを取得するS3バケットのリージョン別ドメイン名。 */
    private static final String S3_DOMAIN = "cloudcart-lab.click.s3.ap-northeast-1.amazonaws.com";

    /** この配信内でS3オリジンを識別するID。既定のキャッシュビヘイビアはこのIDを転送先に指定する。 */
    private static final String ORIGIN_ID = "cloudcart-lab.click.s3.ap-northeast-1.amazonaws.com-mwriwgnyi0s";

    /** 非公開S3へのリクエストに署名するため、このオリジンに関連付ける既存のOrigin Access Control（OAC）のID。 */
    private static final String OAC_ID = "E1IBJWJIMX22B8";

    /** 既定のキャッシュビヘイビアに適用するAWS管理キャッシュポリシー {@code CachingOptimized} のID。 */
    private static final String CACHE_POLICY_ID = "658327ea-f89d-4fab-a63d-7e88639e58f6";

    /**
     * 閲覧者のリクエストを受けたとき（{@code viewer-request}）にURLを書き換える既存のCloudFront FunctionのARN。
     */
    private static final String FUNCTION_ARN = "arn:aws:cloudfront::294145424898:function/cloudcart-clean-urls";

    /** {@link #SITE_DOMAIN} のHTTPS通信でブラウザに提示する、バージニア北部で発行済みのACM証明書のARN。 */
    private static final String CERTIFICATE_ARN = "arn:aws:acm:us-east-1:294145424898:certificate/c6e6d735-a4b5-48db-be3b-fba2ded152a9";

    /** この配信へのリクエストを検査する、CloudFront用の既存AWS WAF Web ACLのARN。 */
    private static final String WEB_ACL_ARN = "arn:aws:wafv2:us-east-1:294145424898:global/webacl/CreatedByCloudFront-1f3025be/66d63001-5834-42ea-9a42-5edc8f52171a";

    /**
     * 既存の配信設定を論理ID {@code WebDistribution} で定義する。
     *
     * <p>
     * スタックを削除しても配信が残るように {@link RemovalPolicy#RETAIN} を指定する。
     *
     * @param scope このスタックを配置する親Construct（通常はCDKのApp）
     * @param id    親Construct内でこのスタックを識別するID
     * @param props デプロイ先のアカウントやリージョンなどのスタック設定
     */
    public CloudCartDeliveryStack(Construct scope, String id, StackProps props) {
        super(scope, id, props);

        DistributionConfigProperty config = DistributionConfigProperty.builder()
                .comment("クラウドネイティブなECサイト作成のためのクラウドフロント")
                .enabled(true)
                .staging(false)
                .aliases(List.of(SITE_DOMAIN))
                .origins(List.of(s3Origin()))
                .defaultCacheBehavior(defaultBehavior())
                .defaultRootObject("") // ルートに test_index.html は割り当てない
                .viewerCertificate(viewerCertificate())
                .webAclId(WEB_ACL_ARN)
                .httpVersion("http2")
                .ipv6Enabled(true)
                .priceClass("PriceClass_All") // 配信エッジの範囲。料金プランの契約とは別
                .restrictions(RestrictionsProperty.builder()
                        .geoRestriction(GeoRestrictionProperty.builder().restrictionType("none").build())
                        .build())
                .build();

        CfnDistribution distribution = CfnDistribution.Builder.create(this, "WebDistribution")
                .distributionConfig(config)
                .tags(List.of(CfnTag.builder().key("Name").value(SITE_DOMAIN).build()))
                .build();
        distribution.overrideLogicalId("WebDistribution"); // 初回取り込み以降も同じ論理IDを維持
        distribution.applyRemovalPolicy(RemovalPolicy.RETAIN);
    }

    /**
     * 既存のOACを使って非公開のS3バケットにアクセスするオリジンを定義する。
     *
     * @return 配信内で {@link #ORIGIN_ID} により識別されるS3オリジン設定
     */
    private static OriginProperty s3Origin() {
        return OriginProperty.builder()
                .id(ORIGIN_ID)
                .domainName(S3_DOMAIN)
                .originAccessControlId(OAC_ID)
                .s3OriginConfig(S3OriginConfigProperty.builder()
                        .originAccessIdentity("") // 旧方式のOAIは使わない
                        .originReadTimeout(30)
                        .build())
                .connectionAttempts(3)
                .connectionTimeout(10)
                .originShield(OriginShieldProperty.builder().enabled(false).build())
                .build();
    }

    /**
     * 静的サイトの既定の配信動作を定義する。HTTPはHTTPSに転送し、GETとHEADを許可する。
     *
     * @return S3を転送先とし、URL書き換え関数とキャッシュポリシーを関連付けたビヘイビア設定
     */
    private static DefaultCacheBehaviorProperty defaultBehavior() {
        return DefaultCacheBehaviorProperty.builder()
                .targetOriginId(ORIGIN_ID)
                .viewerProtocolPolicy("redirect-to-https")
                .allowedMethods(List.of("HEAD", "GET"))
                .cachedMethods(List.of("HEAD", "GET"))
                .cachePolicyId(CACHE_POLICY_ID)
                .compress(true)
                .smoothStreaming(false)
                .grpcConfig(GrpcConfigProperty.builder().enabled(false).build())
                .functionAssociations(List.of(FunctionAssociationProperty.builder()
                        .eventType("viewer-request")
                        .functionArn(FUNCTION_ARN)
                        .build()))
                .build();
    }

    /**
     * ブラウザとCloudFrontの間で使うHTTPS証明書とTLSセキュリティポリシーを定義する。
     *
     * @return 既存のACM証明書をSNIで提示するための設定
     */
    private static ViewerCertificateProperty viewerCertificate() {
        return ViewerCertificateProperty.builder()
                .acmCertificateArn(CERTIFICATE_ARN)
                .minimumProtocolVersion("TLSv1.2_2021")
                .sslSupportMethod("sni-only")
                .build();
    }
}