# 第5章：地図・GPXルート・高低図＆Stravaライブセグメント

[Deutsch](../de/05-maps-routes-climbs-segments.md) | [English](../en/05-maps-routes-climbs-segments.md) | [Español](../es/05-maps-routes-climbs-segments.md) | [Français](../fr/05-maps-routes-climbs-segments.md) | [Italiano](../it/05-maps-routes-climbs-segments.md) | [日本語](../ja/05-maps-routes-climbs-segments.md) | [Nederlands](../nl/05-maps-routes-climbs-segments.md) | [Polski](../pl/05-maps-routes-climbs-segments.md) | [Português](../pt/05-maps-routes-climbs-segments.md)

<a id="gpx-import-and-map-navigation"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 5.1 オフライン OpenStreetMap スタイル、Google Maps ＆ GPX ナビゲーション

**Google Maps** だけでなく、電波の届かない山岳エリアでも安心な地域別 **オフライン OpenStreetMap** ベクター地図で計画ルートをナビゲートできます：

- **オフライン OpenStreetMap とスポーツ別マップスタイル**：
  - アプリ内から地域別の `.map` データと **地形陰影（DEM ヒルシェーディング）** をダウンロードし、圏外でも 100% オフラインで地図を表示できます。
  - **バイク＆グラベル（*Cycling & Gravel*）**：自転車道、舗装路と未舗装グラベルの違い、等高線をくっきり描画します。
  - **ラン＆トレイル（*Running & Trails*）**：歩道、登山道、シングルトラックや森の小径を強調表示し、Google Maps（標準・地形・航空写真）とも自在に切り替えられます。

- **かんたんルートインポート**：
  - ダウンロードフォルダ、メッセージアプリ、または外部サービス（Komoot、Strava、RideWithGPS）から `.gpx` ファイルを **ルート** へ直接取り込めます。
  - 読み込んだルートから、今回のトレーニングで走るコースを選択します。
- **フォローモード（*Follow Track*）と案内**：
  - 予定ルートが地図上に色付きで重ねて表示され、現在地は進行方向矢印付きで中央に表示されます。
  - **ターンバイターン案内**：近づいてくる曲がり角や進路変更を事前に画面へ表示します。
  - **コースアウト警告（`コースアウト判定閾値`）**：ルートから外れた場合、コースへ戻る方向の矢印で視覚的に知らせます。
  - **帰路案内**：*「スタート地点に戻る」* や **家に戻る** 機能により、いつでも迷わず戻れます。

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/05_map_cockpit.png"><img src="../img/05_map_cockpit.png" width="240" alt="マップコックピットとナビゲーション" /></a>
  <br/><sub><em>トラック・高低図・ベルを表示したアクティブなマップコックピット</em></sub>
</td>
</tr>
</table>

---

<a id="interactive-climb-elevation-profile"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 5.2 インタラクティブ高低図と登坂カテゴリー

選択したルートに沿って、**aTrainingTracker** が前方の起伏を事前に解析します：

- **動的標高プロファイル**：総距離・残り距離に沿ったこれからの上りと下りを視覚化します。
- **勾配カラーコーディング**：平坦区間はやさしい緑、中程度の坂は黄色、急勾配の激坂は鮮やかなオレンジや赤で色分けされます。
- **公式クライムカテゴリー**：同期された Strava セグメントでは、公式サイクルレースの登坂等級（*CAT 4*、*CAT 3*、*CAT 2*、*CAT 1*、*HC*）が自動で取り込まれ、高低図上に表示されます。

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/05_gpx_routes.png"><img src="../img/05_gpx_routes.png" width="240" alt="GPXルートと高低図" /></a>
  <br/><sub><em>勾配色分け付き高低図を備えたルート一覧カード</em></sub>
</td>
</tr>
</table>

---

<a id="strava-live-segments"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 5.3 リアルタイム Strava ライブセグメント

走行中に自分の自己ベストやローカルライバルとリアルタイムで競えます：

- **自動接近アラート**：スター（お気に入り）登録済みの Strava セグメントに近づくと、画面下部にライブセグメントカード（*「接近中」*）が自動でスライド表示されます。
- **リアルタイム比較**：自己ベスト（*PR*）、区間記録（*KOM/QOM*）、または目標タイムに対するリード／遅れを1秒単位・1メートル単位で追跡します。
- **セグメント高低図**：ゴール地点までの残り距離と勾配をインタラクティブに表示します。

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/05_live_segments.png"><img src="../img/05_live_segments.png" width="240" alt="Strava ライブセグメント" /></a>
  <br/><sub><em>カウントダウンと高低図付きのライブセグメントプレビュー</em></sub>
</td>
</tr>
</table>

---

[前の章：ライブコックピット＆タブ](04-live-cockpit-tabs.md) | [次の章：お気に入りルート＆クラスタリング](06-automatic-route-clustering.md) | [目次に戻る](index.md)
