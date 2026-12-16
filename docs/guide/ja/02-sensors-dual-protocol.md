# 第2章：センサー・機器＆デュアルプロトコル（BLE＆ANT+）

[Deutsch](../de/02-sensors-dual-protocol.md) | [English](../en/02-sensors-dual-protocol.md) | [Español](../es/02-sensors-dual-protocol.md) | [Français](../fr/02-sensors-dual-protocol.md) | [Italiano](../it/02-sensors-dual-protocol.md) | [日本語](../ja/02-sensors-dual-protocol.md) | [Nederlands](../nl/02-sensors-dual-protocol.md) | [Polski](../pl/02-sensors-dual-protocol.md) | [Português](../pt/02-sensors-dual-protocol.md)

<a id="sensor-pairing-bluetooth-ant"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.1 Bluetooth LE および ANT+ センサーのペアリング

**aTrainingTracker** は、Bluetooth Low Energy（BLE）とネイティブ ANT+ センサーを同時に接続できるマルチプロトコルエンジンを搭載しています：

- **対応プロファイル**：
  - 心拍チェストストラップおよび光学式アームバンド（BLE Heart Rate / ANT+ HRM、HRV・DFA α1 用の拍動間隔 RR データ対応）
  - サイクルパワーメーター（BLE Cycling Power / ANT+ PWR、左右バランス対応）
  - ケイデンス・スピードセンサー（BLE CSC / ANT+ BSC）
  - 自転車用リアビューレーダー＆スマートテールライト（BLE V1/V2 / ANT+ `0x28`/`0x23`）
  - ランニングダイナミクス＆フットポッド（BLE RSC / ANT+ Stride）、温度センサー、BLE iTPMS タイヤ空気圧センサー
- **スキャンと管理**：
  ドロワーメニューから **すべてのセンサー**（*接続済み* / *ペアリング済み* / *登録済み* タブ）を開きます。アプリは範囲内のアクティブな送信機を自動検出し、切断されたセンサーも必要に応じて間隔を空けて再接続を試みます。スイッチで各センサーを簡単にオン／オフでき、`+` ボタンから新しい機器を追加できます。

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_sensor_pairing.png"><img src="../img/02_sensor_pairing.png" width="240" alt="センサーペアリングと一覧" /></a>
  <br/><sub><em>登録済み・ペアリング済みセンサーの一覧画面</em></sub>
</td>
</tr>
</table>

---

<a id="barometric-altitude-calibration"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.2 スマホ内蔵センサー、気圧高度校正＆Open-Meteo DEM

GPS 単体の高度測定には大気や衛星配置による誤差（$\pm 15\text{--}30\text{ m}$）が生じます。スマートフォンに気圧計が搭載されている場合、**aTrainingTracker** は高精度な気圧センサーと地形標高データを組み合わせて活用します：

- **お気に入りの場所**：自宅や定番コースのスタート地点など、正確な海抜高度がわかっている基準地点を登録できます。一覧では拡大された **175×120 dp の地図プレビュー** が表示されます。登録地点でワークアウトを開始すると、気圧高度計が初期ドリフトなしで自動校正されます。
- **手動校正**：メニューまたは高度アイコンからいつでも **高度を校正** シートを開き、現在の基準標高を入力してそのままお気に入りの場所として保存できます。
- **Open-Meteo DEM とバックアップソース**：気圧計、GPS、Google Fused Location に加え、*地形標高 (DEM)* ソースがルートからローカルキャッシュされた標高モデルやオンラインの **Open-Meteo** DEM データと現在地を照合します。

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_altitude_calibration.png"><img src="../img/02_altitude_calibration.png" width="240" alt="気圧高度校正ダイアログ" /></a>
  <br/><sub><em>手動および登録地点ベースの高度校正シート</em></sub>
</td>
</tr>
</table>

---

<a id="priority-and-failover"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.3 センサー優先順位、フェイルオーバー＆バッテリー残量

同じ計測項目に対して複数のセンサーが利用可能な場合（例：BLE と ANT+ のパワー、またはホイールセンサーと GPS の速度）：

1. **ハードウェアホイールセンサーを GPS より優先**：車輪の回転を直接計測するセンサーが常に衛星速度より優先されます（トンネルや深い森で有効）。走行中に GNSS を使ってタイヤ周長を自動校正することも可能です。
2. **途切れないフェイルオーバー**：一方の無線接続が一時的に途切れても、別プロトコル、**ATT-Fused**、または内蔵 GPS が即座に引き継ぎ、記録に空白を残しません。
3. **デュアルプロトコル一覧とバッテリー監視**：**すべてのセンサー** 画面では、BLE センサー（青アイコン、例：*Assioma Duo*、*Garmin Varia RTL515*、*Polar H10*）、ネイティブ ANT+ センサー（黒アイコン、例：*Magene S3+*）、および内蔵・融合ソース（*ATT-Fused*）をバッテリー残量（%）や最終接続時刻とともに一覧表示します。

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_dual_protocol.png"><img src="../img/02_dual_protocol.png" width="240" alt="デュアルプロトコルセンサー一覧とバッテリー監視" /></a>
  <br/><sub><em>BLE・ANT+センサー、ATT-Fused、レーダーとバッテリー残量</em></sub>
</td>
</tr>
</table>

---

<a id="cycling-radar-and-tail-light"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.4 リアビューレーダー＆スマートテールライト（BLE V1/V2＆ANT+）

バージョン 5.0.0 より、**aTrainingTracker** は自転車用リアビューレーダーとスマートテールライト（Garmin Varia、Magene、Bryton、Wahoo など）に全面対応しています：

- **デュアルプロトコル接続**：**Bluetooth LE**（車格・側方追い越し間隔を含む V1 および 2D **V2** テレメトリ対応。V2 対応レーダーが V1 モードの場合は Bluetooth ペアリング案内を表示）とネイティブ **ANT+**（Bike Radar プロファイル `0x28` および Bike Light プロファイル `0x23`）の両方で接続できます。
- **視覚的レーダーオーバーレイ（`RadarEdgeOverlay`）**：
  - **コンパクトバー**：画面の左端または右端に、危険度に応じた色の車両ドットを表示するスリムなバーです。
  - **スマートオーバーレイ**：1D レーダーでは画面端、2D V2 レーダーでは車線幅全体を使って接近車両を表示します。表示形式は **コンパクト表示** または車両シルエット（小型車両・乗用車・大型車両）と距離・接近速度を示す **トップダウン車両** から選べます。
  - **クリア時の表示**：*スリムレール*、*バッジのみ*、*自動非表示（3秒）* から選択可能です。
- **音声・振動アラート＆ワンタップスヌーズ**：
  - 警告モード（*すべて*、*接近*、*高速のみ ≥ 30 km/h*、*消音*）、ヘッドホン向け **3Dステレオ空間オーディオ**（右側／左側通行、車線変更クリック音、速度連動ピッチ変調）、スピーカー音量増幅、触覚バイブレーションを設定できます。
  - **レーダー音声スヌーズ**：クイックメニューから *15分間ミュート*、*30分間ミュート*、*高脅威のみ*、*ライド終了までミュート* をワンタップで切り替えられます。さらに **集団モード音声同期** と **スマート市街地混雑フィルター** が集団走行や低速の渋滞での連続警告音を抑えます。
- **テールライト＆減速ブレーキライト制御**：
  - **レーダーテールライト** シートから制御モード（*手動*、ワークアウト開始／終了に連動する *固定モード*、昼光・トンネル・夕暮れ・接近交通に応じる *自動*）と点灯モード（*オフ（レーダーのみ）*、*点灯*、*プロトン*、*デイフラッシュ*、*ナイトフラッシュ*）を切り替えられます。
  - **StVZO モード**：StVZO 準拠ライトでは点滅モードが自動的に無効化されます。
  - **減速ブレーキライト**：スマホの IMU/GPS が急減速を検知するとテールライトを 2.0 秒間明るく点灯させます（RearVue 820 などハードウェアブレーキセンサー内蔵機器では自動バイパスされます）。

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_radar_light_sheet.png"><img src="../img/02_radar_light_sheet.png" width="240" alt="レーダースマートオーバーレイとテールライト制御" /></a>
  <br/><sub><em>2D レーダースマートオーバーレイとテールライト／音声スヌーズシート</em></sub>
</td>
</tr>
</table>

---

<a id="polar-h10-verity-ecosystem"></a>

## 2.5 Polar H10 ＆ Verity Sense エコシステム

**Polar H10**（心電チェストストラップ）および **Polar Verity Sense**（光学式アームバンド／スイムセンサー）向けに、ネイティブ連携機能を提供しています（オフラインメモリとライブ IMU は Android 13 以上対応）：

- **オフライン内蔵フラッシュバックアップ＆自動バックフィル**：センサー設定で **バックアップ記録** を有効にすると、センサー内部メモリに直接記録します（Polar H10 は心拍＋RR 間隔、Verity Sense は光学 1 Hz 心拍）。BLE 切断後やスマホをロッカーに置いたプール練習の後、終了時に欠損区間を自動補完します。即時同期が届かなかった場合は分析画面に再試行バナー（**今すぐ同期**）が表示されます。
- **200 Hz ライブ IMU ランニングダイナミクス＆ピッチ**：1本の Polar 接続だけで **Polar H10** から胸部 **200 Hz 加速度データ** を取得し、専用フットポッドなしでライブのランニングピッチと **ランニングダイナミクス**（*上下動*、*接地時間*、*接地時間バランス 左/右*、*歩幅*、*上下動比*）を算出します。**Polar Verity Sense** は青LEDセンサーモード時に腕のライブ IMU（ACC/GYRO）でピッチを提供します。
- **Polar Verity Sense スイムモード**：Verity Sense のスイムモードでプール練習を直接記録できます。泳ぎ終えたらセンサーのボタンを押してスイムモードを終了（青 LED へ戻す）し、心拍数とターン時刻をワークアウトへ直接同期できます（第8章 8.2 も参照）。

---

<a id="att-fused-odometry-ekf"></a>

<table>
<tr>
<td width="65%" valign="top" markdown="1">

## 2.6 ATT-Fused 3D オドメトリ＆気圧 EKF

仮想 3D センサー **ATT-Fused** は、水平オドメトリと垂直の高度・勾配フュージョンを1つの柔軟なソースに統合します：

- **位置・速度フュージョン（5状態 EKF）**：**GNSS 位置情報**、ペアリングされた **ホイールセンサー**（GNSS による連続的な **ホイール自動校正** を含む）、およびスマホの **3D ジャイロセンサー** を融合し、トンネルやビル街、深い森林でも途切れない記録を実現します。
- **高度・勾配フュージョン（垂直カルマンフィルター）**：**気圧高度**、**地形標高 (DEM)**（ローカルルートキャッシュ＆Open-Meteo）、長期ドリフト補正用の **GPS 高度**、および **速度カップリング**（停止クランプと $\mathrm{d}h = g \cdot \mathrm{d}s$）を組み合わせ、停止中の誤った獲得標高を防ぎつつ応答性の高い勾配表示を提供します。
- **細かなソース制御**：**すべてのセンサー** 内の **ATT-Fused** をタップすると、*位置・速度フュージョン* と *高度・勾配フュージョン*、および各入力センサーを個別にオン／オフできます。

</td>
<td width="35%" valign="top" align="center">
  <a href="../img/02_att_fused_config.png"><img src="../img/02_att_fused_config.png" width="240" alt="ATT-Fused 3D 設定" /></a>
  <br/><sub><em>ATT-Fused の設定画面（位置・速度・高度・勾配）</em></sub>
</td>
</tr>
</table>

---

[前の章：クイックスタート](01-quick-start.md) | [次の章：装備＆センサーマトリックス](03-equipment-sensor-matrix.md) | [目次に戻る](index.md)
