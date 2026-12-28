# デザイン

[Material 3](https://m3.material.io/) のガイドラインに従い、Expressive のコンポーネントを使います。

## 色、文字、余白

| 種類 | 定義 | 使い方 |
|---|---|---|
| 色 | `ui/theme/Color.kt` | `MaterialTheme.colorScheme.*` |
| 文字、角丸、動き | Material 3 の標準値 | `MaterialTheme.typography.*`、`shapes.*`、`motionScheme.*` |
| 余白 | `ui/theme/Spacing.kt` | `Spacing.*` |

- 画面の背景は `surfaceContainer`、項目の面は `surfaceBright` です。ダークテーマでも項目が背景より明るく見えます。
- 文字とアイコンには、背景と対になる `on〜` の色を使います。
- 配色を変えるときは、`res/values/colors.xml` と `res/values-night/colors.xml` の `window_background` も、背景色に合わせます。

## 画面の作り方

- `AppScreen` で画面を囲み、項目は `ListGroup` に並べます。行の種類は `actionRow`、`switchRow`、`radioRow`、`sliderRow`、`contentRow` です。
- 設定の入口には現在の状態を示し、変更は詳細画面で行います。
- 新しい画面には `@PreviewLightDark` を付けたプレビューを用意します。
- 主要な操作は 1 画面に 1 つの `Button`、次に重要な操作は `FilledTonalButton`、それ以外は `TextButton` を使います。
- 取り消せない操作の前には `AlertDialog` で確認します。

## アクセシビリティ

- 操作できる要素は 48dp 以上にします。
- 意味を持つアイコンには `contentDescription` を付けます。隣に同じ意味の文字がある場合は付けません。
- 状態を色だけで表しません。
- 文字を含む要素の高さを固定しません。
- 横向きなど高さのない画面でも、主要な内容が見えるようにします。

## アイコン

[Material Symbols](https://fonts.google.com/icons) の Android 用 XML を `res/drawable/ic_<名前>.xml` に置き、`MozuIcon` で表示します。
