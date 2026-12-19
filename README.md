---

## title: Spring BootのControllerをJARライブラリ化し、インポートするだけでMarkdownをブラウザ表示する tags: Java SpringBoot Gradle Markdown AutoConfiguration private: false

# はじめに

Spring Boot で作成した「指定ディレクトリ配下の `.md` ファイルなどをブラウザで表示する Controller」を別プロジェクトでも使い回したいとき、JAR ファイルをインポートするだけで有効化できると便利です。

本記事では、`DocsController`（CommonMark を利用）を例に、以下の手順とハマりやすいポイントをまとめます。

1. Spring Boot の **Auto-Configuration（自動構成）** で Controller を自動登録する
2. `bootJar { enabled = false }` で発生する **`-plain.jar` と依存関係の問題** を `maven-publish` で解決する
3. **`application.properties` の正しい配置方法**（ライブラリ側と利用側の棲み分け）
4. 汎用ライブラリ化する前に修正しておきたいコード上の注意点

---

# ライブラリプロジェクトの構成

```text
MdDocumentConverter/
├── build.gradle
└── src/
    └── main/
        ├── java/
        │   └── yokohama/osm/controller/docs/
        │       ├── DocsController.java
        │       ├── base/
        │       │   └── AbstractBaseController.java
        │       └── config/
        │           └── DocsAutoConfiguration.java
        └── resources/
            └── META-INF/
                └── spring/
                    └── org.springframework.boot.autoconfigure.AutoConfiguration.imports
```

> **ポイント**: ライブラリ側の `src/main/resources/` には `application.properties` を含めないでください（理由は後述します）。

---

# 1. Auto-Configuration で Controller を自動登録する

通常、`@SpringBootApplication` は自身のパッケージ配下しかコンポーネントスキャンしません。そのため、別パッケージ（`yokohama.osm.controller.docs`）にある Controller を JAR としてインポートしただけでは認識されません。

そこで、Spring Boot の **Auto-Configuration** の仕組みを使います。

## ① AutoConfiguration クラスを作成する

`DocsController` を Bean 登録する構成クラスを作成します。

```java
package yokohama.osm.controller.docs.config;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Import;
import yokohama.osm.controller.docs.DocsController;

@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@Import(DocsController.class)
public class DocsAutoConfiguration {
}
```

## ② `AutoConfiguration.imports` を配置する

Spring Boot が起動時に自動構成を読み込めるよう、以下のファイルを作成し、上記クラスの完全修飾名を 1 行で記述します。

* **ファイルパス**: `src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`

```text
yokohama.osm.controller.docs.config.DocsAutoConfiguration
```

> **補足**: Spring Boot 2.6 以前を対象とする場合は、`META-INF/spring.factories` に `org.springframework.boot.autoconfigure.EnableAutoConfiguration=yokohama.osm.controller.docs.config.DocsAutoConfiguration` と記述します。

---

# 2. Gradle 設定：`-plain.jar` の罠と依存関係の自動解決

Spring Boot プロジェクトで通常のライブラリ JAR を作ろうとして `bootJar { enabled = false }` を設定すると、`MdDocumentConverter-1.0.0-SNAPSHOT-plain.jar` のみが生成されます。

`plain.jar` には**自身のソースコードとリソースだけが含まれ、`commonmark` などの依存ライブラリは同梱されません**。

## 推奨：`maven-publish` + `mavenLocal()` で依存関係を自動解決させる

Java / Spring Boot のライブラリでは、バージョン衝突を防ぐために依存ライブラリを JAR に同梱せず、**依存関係のメタデータ（`.pom` / `.module`）と一緒にリポジトリへ配置する**のが標準です。

### ライブラリ側の `build.gradle`

```groovy
plugins {
    id 'java-library'
    id 'maven-publish'
    id 'org.springframework.boot' version '3.x.x' // ご利用のバージョンに合わせる
    id 'io.spring.dependency-management' version '1.1.x'
}

group = 'yokohama.osm'
version = '1.0.0-SNAPSHOT'

// Spring Bootの実行可能JAR(Fat JAR)は作らず、通常のJAR名から "-plain" を外す
bootJar {
    enabled = false
}
jar {
    enabled = true
    archiveClassifier = ''
}

dependencies {
    implementation 'org.springframework.boot:spring-boot-starter-web'
    // api にすると利用側からも commonmark が参照可能になり、POM にも記述される
    api 'org.commonmark:commonmark:0.24.0'
    api 'org.commonmark:commonmark-ext-gfm-tables:0.24.0'
}

publishing {
    publications {
        mavenJava(MavenPublication) {
            from components.java
        }
    }
}
```

設定後、ライブラリ側のルートディレクトリで以下を実行します。

```bash
./gradlew publishToMavenLocal
```

これにより、`~/.m2/repository/yokohama/osm/MdDocumentConverter/1.0.0-SNAPSHOT/` に、`MdDocumentConverter-1.0.0-SNAPSHOT.jar` と依存関係が書かれた `.pom` ファイルが配置されます。

### 参考：どうしても単体の JAR ファイルをコピーして使いたい場合

`libs/` フォルダに JAR を直接置いて `implementation files('libs/MdDocumentConverter-1.0.0-SNAPSHOT.jar')` で読み込む運用では、Gradle は依存関係を読み取れません。その場合は以下のいずれかが必要になります。

1. **利用側の `build.gradle` にも `commonmark` 系の依存を追記する**（最もトラブルが少ない）
2. **`shadow` プラグイン（`com.gradleup.shadow`）で `commonmark` だけ同梱した Fat JAR を作る** Spring 関連を `compileOnly` にした上で `shadowJar` を作成する方法ですが、利用側がすでに `commonmark` を使っているとクラス重複やバージョン衝突が起きやすいため、基本的には `maven-publish` によるリポジトリ公開をおすすめします。

---

# 3. 利用側プロジェクトでの導入と `application.properties` の配置

## ① `build.gradle` に依存関係を追加

`mavenLocal()` をリポジトリに追加し、ライブラリを指定します。これだけで `commonmark` 等も自動的に解決されます。

```groovy
repositories {
    mavenCentral()
    mavenLocal() // 追加
}

dependencies {
    implementation 'yokohama.osm:MdDocumentConverter:1.0.0-SNAPSHOT'
}
```

## ② `application.properties` の配置場所と注意点

`application.properties` は**ライブラリ（JAR）側には入れず、適用先（利用側）プロジェクトの `src/main/resources/application.properties` に配置・追記**します。

```properties
document.directory=/path/to/your/docs
```

> ※ Windows 環境でローカルテストする場合は `document.directory=C:/docs` のように `/` 区切りにするとエスケープ不要で安全です。

環境ごとにパスを切り替えたい場合は、起動コマンドの引数で上書きできます。

```bash
java -jar your-app.jar --document.directory=/var/www/docs
```

### ライブラリ側で `application.properties` を含めない理由

ライブラリ JAR の `src/main/resources/` に `application.properties` を含めると、適用先プロジェクトの同名ファイルと競合したり、設定を意図せず上書きしたりする原因になります。

適用先でプロパティ設定を省略しても起動できるようにしたい場合は、**Java コード側でデフォルト値を指定**するのが定石です。

```java
@Value("${document.directory:./documentation}")
private String documentDirectory;
```

*(どうしてもライブラリ側にプロパティファイルを持たせたい場合は、`md-converter-defaults.properties` のような固有ファイル名にし、AutoConfiguration クラスに `@PropertySource("classpath:md-converter-defaults.properties")` を付与してください。)*

## ③ 動作確認

アプリを起動し、ブラウザから以下の URL にアクセスすると Markdown が HTML として表示されます。

```text
http://localhost:8080/documentation/example.md
```

---

# 4. 汎用ライブラリ化前に修正しておきたいコード上のポイント

元の `DocsController` を他プロジェクトでも安全に使い回すために、以下の 5 点を改善しておくことをおすすめします。

| ポイント | 内容 |
| --- | --- |
| **1. `.md` が空で返る問題（最重要）** | `Files.probeContentType(file)` は OS や環境によって `.md` に対して `null` や `text/` で始まらない値を返すことがあります。テキスト系拡張子（`html`, `css`, `js`, `md`）の分岐に入ってから `Files.readString(file)` を呼ぶように変更します。 |
| **2. バイナリ処理のパス固定を解消** | `displayBinary()` 内のパスがハードコードされていると `@Value("${document.directory}")` が無視されます。`documentDirectory` を使うように統一します。 |
| **3. プロパティ未設定時の起動エラー防止** | `@Value("${document.directory:./documentation}")` のようにデフォルト値を付けると、利用側が設定を書き忘れても起動エラーになりません。 |
| **4. パストラバーサル対策** | `normalize()` した上で、`documentDirectory` 配下に収まっているかをチェックし、範囲外であれば `403` または `404` を返すようにします。 |
| **5. 文字コード（UTF-8）の明示** | `MediaType.TEXT_HTML` だけだと環境によって文字化けする場合があるため、`text/html; charset=UTF-8` のように UTF-8 を明示します。 |

## 改善後の `DocsController` サンプル

```java
package yokohama.osm.controller.docs;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import org.commonmark.Extension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;

import yokohama.osm.controller.docs.base.AbstractBaseController;

/**
 * ドキュメントコントローラー
 */
@Controller
public class DocsController extends AbstractBaseController {

    @Value("${document.directory:./documentation}")
    private String documentDirectory;

    private static final String DOCUMENT_FOOTER = """
            文書名：
            版数：
            文書管理区分：社外秘
            著作権表示：Copyright © 2026 Trademark
            取扱条件：権利者の許可なく複製・転載・再配布を禁止
            対象製品：ProductName
            対象バージョン：1.0.0-SNAPSHOT
            """;

    @GetMapping(value = "/documentation/{*path}")
    @ResponseBody
    public ResponseEntity<?> view(@PathVariable String path) throws IOException {
        // 先頭の / を除去
        String normalizedPath = path.startsWith("/") ? path.substring(1) : path;

        // パストラバーサル対策
        Path baseDir = Paths.get(documentDirectory).toAbsolutePath().normalize();
        Path file = baseDir.resolve(normalizedPath).normalize();

        if (!file.startsWith(baseDir) || !Files.exists(file) || Files.isDirectory(file)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }

        int dotIndex = normalizedPath.lastIndexOf('.');
        String suffix = (dotIndex >= 0) ? normalizedPath.substring(dotIndex + 1).toLowerCase() : "";

        return switch (suffix) {
            case "html" -> ResponseEntity.ok()
                    .contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                    .body(Files.readString(file, StandardCharsets.UTF_8));

            case "css" -> ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType("text/css; charset=UTF-8"))
                    .body(Files.readString(file, StandardCharsets.UTF_8));

            case "js" -> ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType("application/javascript; charset=UTF-8"))
                    .body(Files.readString(file, StandardCharsets.UTF_8));

            case "md" -> ResponseEntity.ok()
                    .contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                    .body(renderMarkdown(Files.readString(file, StandardCharsets.UTF_8)));

            default -> displayBinary(file);
        };
    }

    private String renderMarkdown(String markdown) {
        List<Extension> extensions = List.of(TablesExtension.create());
        Parser parser = Parser.builder().extensions(extensions).build();
        HtmlRenderer renderer = HtmlRenderer.builder().extensions(extensions).build();
        Node document = parser.parse(markdown);

        return """
                <html>
                <head>
                    <meta charset="utf-8">
                    <meta name="viewport" content="width=device-width, initial-scale=1.0">
                    <link rel="stylesheet" href="https://cdnjs.cloudflare.com/ajax/libs/github-markdown-css/5.9.0/github-markdown-light.css" integrity="sha512-98hvadaWaBkOocoSiv9fsCWjARw76ouFE7C6hSV3Rtf1urCwQbn5QiDMGJwo+g1pa/Z/2P8qIlNf/TEs+L6bDg==" crossorigin="anonymous" referrerpolicy="no-referrer">
                </head>
                <body class="markdown-body">
                """
                + renderer.render(document)
                + "<pre>" + DOCUMENT_FOOTER + "</pre>"
                + """
                </body>
                </html>
                """;
    }

    public ResponseEntity<byte[]> displayBinary(Path file) throws IOException {
        byte[] content = Files.readAllBytes(file);
        String mimeType = Files.probeContentType(file);
        MediaType mediaType = mimeType != null
                ? MediaType.parseMediaType(mimeType)
                : MediaType.APPLICATION_OCTET_STREAM;

        return ResponseEntity.ok()
                .contentType(mediaType)
                .body(content);
    }
}
```

---

# まとめ

* **自動有効化**: `@AutoConfiguration` と `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` を使うと、利用側でコンポーネントスキャンの設定を書かずに Controller を組み込めます。
* **依存関係の配布**: `bootJar` を無効化した `-plain.jar` を直接コピーするのではなく、`java-library` + `maven-publish` でローカル Maven リポジトリ（または社内リポジトリ）に公開すると、依存ライブラリ（`commonmark` など）も含めて利用側で自動解決されます。
* **設定ファイルの分離**: ライブラリ JAR には `application.properties` を含めず、デフォルト値は `@Value("${document.directory:./documentation}")` で持たせ、環境ごとのパスは利用側の `application.properties` や起動引数で上書きします。