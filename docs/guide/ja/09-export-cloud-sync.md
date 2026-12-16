# 第9章：データ主権・エクスポート＆クラウド同期

[Deutsch](../de/09-export-cloud-sync.md) | [English](../en/09-export-cloud-sync.md) | [Español](../es/09-export-cloud-sync.md) | [Français](../fr/09-export-cloud-sync.md) | [Italiano](../it/09-export-cloud-sync.md) | [日本語](../ja/09-export-cloud-sync.md) | [Nederlands](../nl/09-export-cloud-sync.md) | [Polski](../pl/09-export-cloud-sync.md) | [Português](../pt/09-export-cloud-sync.md)

<a id="local-sqlite-data-ownership"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.1 100% ローカル SQLite データ主権、オープンソース＆無料コア機能

**aTrainingTracker** は厳格なプライバシー保護、オープンソースの透明性（GPLv3）、そして完全なデータ自己決定権を理念としています：

- **アカウント登録不要**：アカウント作成、メールアドレスの入力、パスワードの管理は一切不要です。
- **完全ローカル保存**：すべてのワークアウト、トラックポイント、センサー校正値、装備データはスマートフォン内の標準 SQLite データベースに安全に保存されます。
- **透明な無料コア機能＆サポーター制度**：ワークアウト記録、地図、スマホの全内蔵センサー（GPS、ATT-Fused、気圧計）、外部 BLE/ANT+ センサー 1台、およびオフラインエクスポート（GPX/TCX/FIT）は 100% 無料かつ広告なしです。任意の自由価格（Pay-What-You-Want）サポータープランでは外部センサー接続数の上限が解除され、継続的な開発を直接支援できます。
- **既存トレーニングのインポート**：**エクスポート・インポート・バックアップ** から過去のアクティビティ（`.fit`、`.tcx`、`.gpx`、Strava 一括アーカイブ）および完全な `.attbackup` バックアップをローカルデータベースへ直接取り込めます。

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/09_backup_sync_tab.png"><img src="../img/09_backup_sync_tab.png" width="240" alt="エクスポート・インポート・バックアップ画面" /></a>
  <br/><sub><em>メニュー内のエクスポート・インポート・バックアップ画面</em></sub>
</td>
</tr>
</table>

---

<a id="file-formats-fit-tcx-gpx"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.2 オープンファイル形式＆生 Polar センサーサイドカー出力

データは完全にポータブルであり、**エクスポート** ダイアログから柔軟に出力できます：

- **`.fit`（Flexible and Interoperable Data Transfer）**：Garmin/Dynastream 準拠のバイナリ標準形式で、全センサーテレメトリ（パワー、ケイデンス、左右バランス、心拍数、ランニングダイナミクス）を格納します。
- **`.tcx`（Training Center XML）**：ラップスプリットと GPS ポイントを含む XML 形式です。
- **`.gpx`（GPS Exchange Format）**：地図サービスや各種ナビ機器向けの汎用フォーマットです。
- **`Golden Cheetah JSON`**：オープンソースのデスクトップ分析ソフト Golden Cheetah と直接連携できます。
- **`.csv`**：表計算ソフトや Python での独自分析に適した生データ表形式です。
- **生センサーサイドカー出力（`.polar_raw.csv.gz`＆`.phone_raw.csv.gz`）**：高頻度の Polar PMD 生データ（200 Hz IMU、ECG/RR など）や任意のスマホ生センサー（IMU、気圧計、GNSS）は、メインの SQLite データベースを肥大化させないよう圧縮済みの別ファイル（サイドカー）に保存されます。*エキスパート設定* で保持期間（*オフ*、*7日*、*30日*、*すべて保持*）を選択し、必要時に `.polar_raw.csv.gz` をダウンロードフォルダへ直接書き出せます。

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/09_fit_export.png"><img src="../img/09_fit_export.png" width="240" alt="エクスポート形式の設定" /></a>
  <br/><sub><em>エクスポートダイアログでの出力形式選択</em></sub>
</td>
</tr>
</table>

---

<a id="cloud-backup-and-strava-sync"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 9.3 自動バックアップ（Dropbox／Google ドライブ）、Health Connect＆Strava

端末の故障や機種変更に備えてトレーニング履歴を保護し、外部サービスとは自分の条件でのみ連携できます：

- **自動クラウドバックアップ**：定期的（例：毎日）なバックアップを個人用の **Dropbox** または **Google ドライブ** へ自動保存するよう設定できます。
- **モバイル通信量の節約**：Wi-Fi 接続時のみアップロードするように制限できます。
- **Android Health Connect（任意・ローカル完結）**：完了したワークアウトやテレメトリを任意で Health Connect へ書き出したり、夜間の安静時 HRV・安静時心拍・睡眠データをローカルで読み込んで回復トレンドに活用したりできます（データが端末外に送信されることはありません）。
- **Strava 同期**：Strava アカウントを連携すると、保存後すぐにアクティビティを自動アップロードできます（希望に応じてアクティビティ説明文にコンパクトなレーダートラフィック概要を追記できます）。

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/09_dropbox_backup.png"><img src="../img/09_dropbox_backup.png" width="240" alt="Dropbox バックアップ設定" /></a>
  <br/><sub><em>Dropbox への自動データベースバックアップ設定</em></sub>
</td>
</tr>
</table>

---

[前の章：ワークアウト後分析＆期間](08-workout-aftermath-periods.md) | [目次に戻る](index.md)
