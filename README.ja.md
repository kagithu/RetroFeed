# RetroFeed

[English README](README.md) · [Legacy viewer documentation in English](legacy-viewer/README.en.md)

RetroFeed は、FxTwitter API を利用して X/Twitter の公開投稿を閲覧する読み取り専用 Android クライアントです。Android 2.0/API 5 対応の軽量ビューアーと、別モジュールの現行 Android 向けランチャーを含みます。
アプリの表示言語は日本語・英語に対応し、端末の言語設定に従います。

> 非公式の独立プロジェクトです。Xへのログイン、非公開アカウントの閲覧、投稿・いいね・リポストには対応していません。
>
> **開発について:** 本プロジェクトはAI支援による「バイブコーディング」で作成されました。実装や説明に誤りが含まれる可能性があるため、利用前に動作を確認してください。

## 機能

### レガシービューアー (`legacy-viewer`)

- 選択した公開アカウントのフォロー先からフィードを作成し、最大数を制限して並列取得します。更新中もキャッシュ済みフィードを表示します。
- 「ホーム」「つながり」「見つける」「アカウント」の4タブ。
- ヘッダー・アイコン画像、自己紹介、件数を含む公開プロフィール。
- 投稿詳細、取得可能な返信、引用投稿、明示操作で開くAPI生データ。
- 画像・返信・引用・リポスト・保存済み投稿の分類と、読み込み済み投稿のハッシュタグ集計。
- 端末内ブックマーク、Android共有、リンクコピー。
- 公開アカウントの定期確認と任意の新着通知。
- キャッシュ設定と端末内のリクエスト数表示。

このフィードは公開プロフィールの投稿一覧から作る近似フィードで、Xの個人向けホームタイムラインではありません。全体検索はFxTwitter側の提供状況に依存し、利用できない場合は端末内の読み込み済みデータを検索します。

APIの挙動、制限、プライバシー、レガシービルドの詳細は [`legacy-viewer/README.md`](legacy-viewer/README.md) を参照してください。

### 現行 Android ランチャー (`app`)

端末のブラウザーで `https://x.com/home` を開く簡易ランチャーです。Android 6.0/API 23 以降が必要です。

## ビルド

### レガシービューアー

レガシーモジュールはルートの現行Androidプロジェクトから分離しています。`minSdkVersion 5`、Java 7互換ソースを対象に、Android Gradle Plugin 3.0.0、Gradle 4.1、JDK 8、Android SDK Platform 26、Build Tools 26.0.2を使用します。

JDK、Gradle、Android SDKとアーカイブはサイズ・配布条件のためGitに含めていません。 [`legacy-viewer/README.md`](legacy-viewer/README.md) に従って `tools\` 以下へ準備し、次を実行します。

```powershell
.\build-legacy.ps1
```

APKは `legacy-viewer\build\outputs\apk\debug\` に出力されます。

### 現行 Android ランチャー

Android Studio、または JDK 17、Gradle 8.9以降、Android SDK Platform 35、Android Gradle Plugin 8.7.3を使います。

```powershell
gradle assembleDebug
```

## プライバシーと安全性

- Xのパスワード、Cookie、認証トークンを要求・保存しません。
- APIと画像の通信はHTTPSで行い、通常の証明書検証を使用します。
- APIと画像のリクエストには、プロジェクト名とリポジトリURLを含む固有の `User-Agent` を付けます。
- 公開エンドポイントの返却情報だけを表示します。仕様や提供状況は変更されることがあります。
- Android 2.xはサポート終了済みです。リスクの低い公開情報閲覧に限定してください。
- UI参考画像、ビルド出力、SDK/JDK、アーカイブはGit管理対象外です。

## FxTwitter の帰属表示・ライセンスについて

RetroFeedは、FxEmbedプロジェクトが運営するFxTwitter公開APIへリクエストを送る独立クライアントです。FxTwitter/FxEmbedはX Corp.と提携・承認関係にありません。FxEmbedのソースリポジトリはMIT Licenseで公開されていますが、そのライセンスが適用されるのはソースコードであり、ホストされたAPI、稼働、返却データではありません。RetroFeedはFxEmbedのソースコードを同梱・再配布していません。APIの利用条件、制限、提供状況はサービス側に従います。[FxTwitter APIドキュメント](https://docs.fxembed.com/api/twitter/) と [FxEmbedのリポジトリ／ライセンス](https://github.com/FxEmbed/FxEmbed) を参照してください。

RetroFeed自身のソースコードには、現在、別途の利用ライセンスを設定していません。

## 背景

[`REUSE_ANALYSIS.md`](REUSE_ANALYSIS.md) に、TweetEnabler-plusの初期調査と独立した公開データビューアーを選んだ理由を記録しています。 [English analysis](REUSE_ANALYSIS.en.md)。TweetEnabler-plusやTwitter公式アプリのコード・画像などは含めていません。
