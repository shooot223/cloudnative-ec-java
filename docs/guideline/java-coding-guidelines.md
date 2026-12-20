# CloudCart Javaコーディング規約

対象：ECSの業務API、購入完了メールのLambda、AWS CDK（Java）。Java 21を基準とする。Spring Boot・MyBatisの規則は、それらを使うモジュールだけに適用する。

機能を実装するときは、まず機能IDで設計書とUT仕様書（TCF）を開く。**機能設計書は「何を受け取り、どの条件で何を返すか」、この規約は「その処理をどこに、どう書くか」を決める。** 設計書とコードの契約が異なるときは、実装の都合でどちらかを変えず、違いを明示する。

## 1. 命名・書式・コメント

| 対象 | 規約 | 例 |
|---|---|---|
| 機能に属する型 | **機能ID＋業務名＋役割**。IDは大文字・数字・アンダースコアを原表記のまま使い、後続はUpperCamelCase | `APU004_03PlaceTestOrderBusiness`、`APU003_02AddCartItemRequest` |
| メソッド・変数 | lowerCamelCase。メソッドは動作、変数は値の意味を表す | `findOrderById`、`isAvailable`、`totalQuantity` |
| 定数・パッケージ | 定数はUPPER_SNAKE_CASE、パッケージは小文字 | `MAX_QUANTITY`、`com.cloudcart.infra` |
| 書式 | 既存フォーマッタを優先。未設定ならスペース4個、開始波括弧は同じ行。1行の分岐でも波括弧を付ける | 変更と無関係な一括整形はしない |
| 依存・状態 | 依存はコンストラクタで受け取り、フィールドは原則 `private final`。リクエスト情報を共有フィールドに保存しない | `private final OrderMapper orderMapper;` |
| コメント | 宣言にはJavadoc、処理のまとまりには日本語の行コメントを書く | 1.3の例を参照 |

値がないこととゼロを区別する。たとえば公開商品の `stockQuantity == null` は数量非公開であり、在庫切れを意味しない。0件が正常な一覧は空リストを返す。円額・税率・数量を混同せず、小数計算は `BigDecimal` を使う。税込単価の丸めは共通機能 COM001_13 に任せ、呼び出し側で再度丸めない。

### 1.1 機能IDをクラス名の先頭に付ける

機能一覧の現行IDを使う。たとえば注文確定のIDは `APU004_03`。直後に区切りを追加せず、`APU004_03PlaceTestOrderController` と書く。旧IDや省略形は使わない。Javaのソースファイル名も型名に合わせる。

| 対象 | 命名例・判断基準 |
|---|---|
| 個別API | Controller、Business、専用Mapper、DTO（recordを含む）には**担当APIのID**を付ける。例：`APU004_03PlaceTestOrderController`、`APU004_03PlaceTestOrderBusiness` |
| 共通機能・非同期機能 | **その機能自身のID**を使う。例：`COM001_09ApplicationLogWriter`、`BAT001_01OrderCompletedEmailHandler`。呼び出すAPIごとに複製しない。 |
| テストクラス | 対象クラス名に `Test` を付ける。例：`APU004_03PlaceTestOrderBusinessTest`。テストケース単位のIDは第7章に従う。 |
| 機能IDのない型 | Spring Bootの起動クラス、CDKのApp・Stackなど、特定機能に属さない型にはIDを付けない。複数機能で使うMapper等に、最初の呼び出し元のIDを流用しない。 |

IDを付ける対象はJavaの型名。メソッド名、パッケージ名、APIのURL、JSON項目名、CDKのConstruct IDにはこのルールを適用しない。

### 1.2 パッケージは役割ごとに分ける

ECSのJavaソースは `ecs/src/main/java/com/cloudcart/api/` を基点にする。**Controllerは `controller/`、Businessは `business/`** に置く。フォルダと `package` 宣言を一致させ、パッケージ名はすべて小文字にする。

| 配置先（基点からの相対パス） | 配置するもの | クラス名の例 |
|---|---|---|
| `controller/` | HTTPの受付・応答 | `APU004_03PlaceTestOrderController` |
| `business/` | 機能固有の判定・更新手順 | `APU004_03PlaceTestOrderBusiness` |
| `mapper/` | SQLを呼ぶMyBatisインターフェース | `APU004_03PlaceTestOrderMapper` |
| `dto/request/`、`dto/response/` | APIの入力型・出力型 | `APU003_02AddCartItemRequest` |
| `common/logging/` | 複数機能から使う共通ログ部品 | `COM001_09ApplicationLogWriter` |

例：`business/APU004_03PlaceTestOrderBusiness.java` の先頭は `package com.cloudcart.api.business;`。クラスが増えたら `business/order/` などのサブパッケージを追加できる。必要なときに作成し、空フォルダは先に作らない。テストは `src/test/java/` 配下で対象クラスと同じパッケージに置く。LambdaやCDKでは、そのモジュールの役割に応じて `handler/` や `stack/` を使う。

### 1.3 Javadocと処理コメントの書き分け

- **宣言の直前にJavadoc（`/** ... */`）を書く。** クラス・インターフェース・recordには責務を、公開するコンストラクタ・メソッド、および業務判断を含む内部メソッドには「何をするか」を先頭の1文に書く。アノテーションがある場合は、その上に置く。
- **本文1行目は概要を1文で書き、末尾に `<br>` を付ける。2行目から具体的な処理を書く。** メソッドなら、何を対象に、どの条件で、何を取得・更新・返却するかを示す。DTOや定数など自ら処理しないものは、どこで何に使うかを記す。詳細と `@param` 等のタグの間には空行を1行入れる。
- 引数ごとに `@param`、戻り値がある場合は `@return`、呼び出し側が知る必要のある例外は `@throws` で**発生条件**を書く。コンストラクタと `void` メソッドに `@return` は書かない。recordの各要素は型のJavadocの `@param` で説明する。定数には単位・対象・用途を書く。
- **メソッドの中では、業務上の処理が切り替わる直前に `//` コメントを書く。** 入力検証、既存注文の照合、DB更新、外部通知など、コメントを順に読むだけで流れが追える粒度にする。特に「なぜこの条件で処理を終えるか」「なぜこの順番か」を書く。`// ifで判定する` のように構文を読み上げるだけのコメントは不要。
- コードの変更で引数・戻り値・判定条件・処理順が変わったら、対応するコメントも同じ変更で直す。

**例：公開商品詳細のBusiness内のメソッド（抜粋）。** Javadocは呼び出し元が知るべき戻り値の意味を、行コメントは分岐の業務上の理由を示す。

```java
/**
 * 公開商品詳細で購入者に表示する在庫数の上限（個）。<br>
 * 販売中の商品の実在庫を表示するか、数量を非公開にするかの判定に使う。
 */
private static final int STOCK_DISCLOSURE_LIMIT = 10;

/**
 * 公開商品詳細に表示する在庫数を決定する。<br>
 * 販売中で在庫が10個以下なら実数を返し、販売停止中または11個以上なら {@code null} を返す。
 *
 * @param onSale 販売中であればtrue
 * @param stockQuantity DBから取得し、非負であることを確認済みの在庫数（個）
 * @return 表示する在庫数。数量を公開しない場合は {@code null}
 */
private Integer resolveVisibleStockQuantity(boolean onSale, int stockQuantity) {
    // 販売を停止した商品では、在庫が残っていても個数を公開しない。
    if (!onSale) {
        return null;
    }

    // 販売中は残り10個以下で実数を表示する。0個は在庫切れとして表示する。
    return stockQuantity <= STOCK_DISCLOSURE_LIMIT ? stockQuantity : null;
}
```

## 2. ECS API：どのクラスに何を書くか

| 書く場所 | 担当する処理 | ここには書かない処理 |
|---|---|---|
| 共通受付・親Controller | 共通ヘッダー・認証情報の取扱い、要求の構造確認、共通応答の組み立て。担当部品は共通設計書に従う | 機能固有の在庫・注文判定 |
| 個別Controller | 親Controllerを継承し、受付済みの入力と実行主体をBusinessに渡す。結果を親の応答メソッドに渡す | DTOの再検証、SQL、トランザクション開始、例外ごとのJSON作成 |
| Business | DTOの値を検証し、項目間チェック、DBの状態・所有者の判定、更新の順序と範囲を決める | HTTPレスポンスの直接操作、既存の共通計算の複製 |
| MyBatis Mapper / XML | 必要な列を検索・登録・更新し、行・件数をBusinessに返す | HTTPエラーや顧客向けメッセージの決定 |
| Request / Response DTO | APIで公開する項目と型を定義する | DB行の丸ごと返却、トークンや内部フラグの混入 |

共通機能は設計書で指定されたものを呼ぶ。継承元で済む処理を個別Controllerから再度呼ばない。例：管理者の利用権限確認は COM002_01、例外から応答への変換は COM001_08。単項目チェック用の独自共通クラスは作らない（COM001_03は欠番）。

## 3. 入力チェック：カート追加を例に

APU003_02の `quantity` は「JSONの整数、必須、1〜99,999」。何が間違っているかによって、検出する場所を分ける。

| 入力例（ほかの項目は正常） | 検出する場所 | 結果 |
|---|---|---|
| `"quantity": "2"`、または未定義のJSON項目 | 共通受付（COM001_10）。文字列を数値に暗黙変換しない | `INVALID_REQUEST`。Businessを呼ばない |
| `quantity` 項目なし、null、0、100000 | Businessの先頭で、DTOに対して `Validator.validate` を実行 | `VALIDATION_ERROR`。DB更新を行わない |
| `"quantity": 2` | Businessが既存カート数量と最新在庫を照合 | 合計が在庫を超えれば追加しない。エラーは機能設計に従う |

DTOの抜粋（数量だけを示す。実際のDTOには商品IDなども含む）：

```java
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * カート追加APIで受け取る入力値を保持する。<br>
 * 今回追加する数量をBusinessへ渡し、入力チェックと在庫照合に使用する。
 *
 * @param quantity 今回追加する数量（個）。1〜99,999
 */
public record APU003_02AddCartItemRequest(
        @NotNull @Min(1) @Max(99_999) Integer quantity
) {}
```

`Integer` にすると、未指定と0を区別できる。アノテーションを付けただけでは検証は走らない。Businessが注入済みの `Validator` を呼び、違反があれば共通例外処理が扱える入力エラーに変換する。Controllerの `@Valid` と二重実行しない。各フィールドが正しくても成立しない組み合わせや、DBを見ないと分からない条件はBusinessに書く。

## 4. PostgreSQL・MyBatis・トランザクション

### 4.1 SQLはMapper XMLに書く

DBはPostgreSQL、ECSからのDBアクセスにはMyBatisを使う。アプリから実行する検索・登録・更新・削除のSQLはMapper XMLにまとめる。JavaのMapperインターフェースには引数と戻り値を宣言し、Businessはそのメソッドを呼ぶ。SQLをJava文字列や `@Select`・`@Update` 等に重ねて定義しない。テーブル作成・変更用のマイグレーションSQLはこのルールの対象外。

| ファイル（`ecs/src/main/` からの相対パス） | 記載する内容 |
|---|---|
| `java/com/cloudcart/api/mapper/APU002_02PublicProductDetailMapper.java` | `@Mapper` を付けたインターフェースとメソッドの契約 |
| `resources/mapper/APU002_02PublicProductDetailMapper.xml` | 同じ機能ID・同じ基本ファイル名で、SQLと結果のマッピングを定義 |
| `resources/application.properties` | `mybatis.mapper-locations=classpath*:/mapper/**/*.xml` でXMLの読込先を指定 |

**対応例：** 公開商品詳細の検索から、説明用に商品名の取得だけを抜粋する。

```java
package com.cloudcart.api.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 公開商品詳細で表示する商品情報を検索する。<br>
 * 商品詳細Businessから商品IDを受け取り、Mapper XMLで定義した検索結果を返す。
 */
@Mapper
public interface APU002_02PublicProductDetailMapper {
    /**
     * 商品詳細に表示する商品名を取得する。<br>
     * 指定した商品IDで公開中かつ未削除の商品を検索し、該当しなければ {@code null} を返す。
     *
     * @param productId 商品ID
     * @return 商品名。対象がなければ {@code null}
     */
    String findPublicProductName(@Param("productId") long productId);
}
```

```xml
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN"
        "https://mybatis.org/dtd/mybatis-3-mapper.dtd">
<mapper namespace="com.cloudcart.api.mapper.APU002_02PublicProductDetailMapper">
    <select id="findPublicProductName" resultType="java.lang.String">
        SELECT name
        FROM products
        WHERE id = #{productId}
          AND is_deleted = FALSE
          AND publish_status = 'PUBLIC'
    </select>
</mapper>
```

XMLの `namespace` はJavaの完全修飾インターフェース名、`select` 等の `id` はメソッド名、`#{productId}` は `@Param("productId")` の名前に一致させる。パッケージやメソッドを改名するときはXMLも同時に更新する。

### 4.2 SQL・トランザクションの実装ルール

- APIのID表現とDBの型を区別する。設計が「JSONでは文字列、DBではBIGINT」なら、Businessで形式・範囲を検証してから一度だけ `Long` に変換する。
- 値は `#{productId}` のようにバインドする。検索値・列名・並び順をユーザー入力から `${...}` でSQLに直接挿入しない。並び順が選択式なら、許可した選択肢から固定SQLを選ぶ。
- Mapperでは取得列・検索条件・更新対象を明記する。たとえば公開商品詳細では、一覧画面を経由したかに関係なく、商品ID・公開状態・論理削除状態で絞り込む。
- トランザクションは**一緒に成功・失敗させる業務操作**に設定する。対象行・ロック順序は機能設計に従う。更新件数0を無条件に成功とせず、不存在・競合など仕様上の分岐を判定する。
- ロールバックが必要な例外をトランザクション内で捕捉して正常終了しない。Springの宣言的トランザクションを使う場合、同じインスタンス内の自己呼び出しを境界にしない。

**購入確定の例（APU004_03）：** 注文・明細・在庫減算・カート反映を注文トランザクションで確定する。新規注文のコミット成功を確認した後、ECSが購入完了メール用SQSへ `SendMessage` を実行する。ロールバック時と、同じ操作に対して既存の成功結果を返す場合は送信しない。コミット後にSQS送信が失敗しても、注文を失敗に書き換えない。

## 5. 例外・応答・ログ

- ECSの業務APIは原則HTTP 200と共通JSON（`requestId`、`data`、`error`）を使う。業務の成否はステータスだけで判断しない。Gatewayが認証で拒否した応答やLambdaの処理結果には、この形式を強制しない。
- 例外は対処できる境界で扱う。変換時は元の例外を原因として保持し、同じ失敗を各層で重複記録しない。公開コード・文言は「機能一覧」09の定義を使う。例外文・SQL・入力値・内部で期待する固定値を利用者に返さない。公開する項目エラーがない場合は `fieldErrors: []` とする。
- ログは COM001_09 を使う。API内の追跡には `requestId`、ECSからLambdaへの追跡には `eventId` やSQSの `messageId` を使う。アクセストークン、Cookie、メールアドレス、リクエストやSQSメッセージの本文全体は出力しない。

## 6. Lambda・CDKで変わる点

| 対象 | 実装時のルール |
|---|---|
| メール送信Lambda（BAT001_01） | HandlerがSQSの各レコードから `messageId` と `body` を取得し、Businessが本文のJSONをDTOに変換・検証してSESへ渡す。失敗したレコードのIDを部分バッチ応答で返す。SES受付を「配達済み」と記録しない。 |
| CDK（`iac/`） | `CloudCartApp` はStackの登録・接続を担当する。S3やCloudFrontの設定は対応するStackに置く。取り込み済みリソースのConstruct ID・論理IDを整形のついでに変えない。新規リソース間の参照はCDKの属性で渡し、デプロイ後に実ARNを転記しない。 |

## 7. テストとレビュー

JUnitのテストは「準備 → 実行 → 確認」の順に書く。メソッド名は何を保証するか分かる名前にし、`@DisplayName` などでTCFのテストIDに対応させる。IDは既存の `機能ID_01_連番`（正常系）／`機能ID_02_連番`（異常系）を使い、連番は3桁とする。既存TCFがある場合は採番し直さない。

| テストの対象 | 確認すること |
|---|---|
| Controller | 受付済み入力をBusinessに渡し、契約どおりの共通JSONを返す。共通受付の違反でBusinessに進まないことは、受付を含むテストで確認する。 |
| Business | 正常系・境界値・異常系を選ぶ。数量なら0、1、99,999、100,000。拒否時には更新Mapperを呼ばないことも確かめる。 |
| Mapper・トランザクション | PostgreSQLで検索条件、更新件数、制約、ロールバック後の状態を検証する。MapperをモックしたUTだけではSQLやコミット順序を検証したことにしない。 |
| 外部サービス | UTではSQS・SESのクライアントを差し替える。注文成立後の送信失敗で「注文成功のまま」、既存成功の再取得で「送信0回」を区別する。 |

**PRを出す前に：** ① APIの型・null・エラーコードが設計書と一致するか、② 認可や単項目チェックを二重実装していないか、③ 失敗時にDB更新や通知が余分に走らないか、④ ログに入力値が漏れないかを確認する。変更したモジュールでGradle Wrapperの `check` を実行し、未実施の確認はPRに理由を書く。IaCのテンプレート検証は既存CIに従う。

**ソースの読みやすさの確認：** 機能IDで実装とテストを検索できるか。ファイルの配置と `package` 宣言が一致しているか。IDEでメソッドにカーソルを合わせたとき、概要の次の行から具体的な処理が読め、引数・結果・例外を判断できるか。処理コメントを順に読んで主要な分岐と更新の順序を追えるか。
