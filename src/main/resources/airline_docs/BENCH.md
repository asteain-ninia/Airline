# 試験場の使い方と、結果の読み方

試験場は、本物の専用サーバー(Minecraft 1.21.1、Create、Create Aeronautics、Sable、MineColonies、空路 MOD)です。型どおりの機体を 1 機つくり、**機体のレバーだけ**で動かして(空路 MOD の自動操縦と同じ手段)、測った値を JSON に書きます。機体を外から押したり、中身を書き換えたりは、していません。

## 使い方

```
python tools/bench.py <型のファイル .json、または MOD に入っている型の名前>
       [--mode all|raw|static|legs|dock] [--sprint]
       [--out <結果の .json>] [--log <記録の名前>]
       [--leg <ブロック>] [--offset <ブロック>]
       [--outline <機首側>x<尾側>x<片側の幅>x<高さ>] [--fast]
```

| 引数 | 中身 |
| --- | --- |
| 型 | `.json` で終わればファイル(その名前が型の名前になる)。そうでなければ、MOD に入っている型の名前(`koeda`・`stratus`・`oonagi`) |
| `--mode` | 何を測るか(下の「何をするか」)。既定は `all` |
| `--sprint` | 早回し。サーバーが追いつく限り速く刻む。測るのは刻みの数なので、結果は変わらない |
| `--out` | 結果の写しを置く場所。書かなければ、下の決まった場所だけ |
| `--log` | 結果と記録のファイルの名前の頭。既定は `bench` |
| `--leg` | 自動操縦の直進の長さ。既定は 80。長い航路を保てるかを見るときに延ばす(20 より短くはならない) |
| `--offset` | 直進の航路を、機体の右へこれだけずらして始める(航路への乗り方を見る) |
| `--outline` | 級の外寸より大きい機体を測るときの、試験場だけの枠(例 `5x7x4x12`)。この枠が要る型は、MOD にはそのままでは入れられない |
| `--fast` | 遅い機体にも、速い機体の止まり方(制動、終わりぎわの寄せ)を当てる。自動操縦のその部分を確かめるためのもの |

- 結果は `run-logs/bench/<記録の名前>-<型の名前>-report.json` に、サーバーの記録は `run-logs/<記録の名前>-<型の名前>.log` に書かれます。
- 終了コードは、結果が書けたら 0(結果の `ok` が `false` でも 0)、サーバーが結果を書かずに終わったら 1 です(サーバーの記録を見ます)。
- 掛かる時間は、早回しなしで、`static` が約 1 分、`raw` が約 4 分、`all` が約 8 分です。30 分で打ち切ります。
- サーバーは Gradle のタスク `runBench` で起動します。同時に動くサーバーの数を抑える順番待ちは、`tools/run_gradle.py` が取ります。**同じフォルダで試験が走っている間は、ビルドしないでください**(リポジトリ直下の `README.md` の「ビルドと試験」)。

## 何をするか

| モード | すること |
| --- | --- |
| `static` | ① 発着場(床が y = 99)の上に機体を組む。② 質量・重心・気嚢を読む。③ **発着場に固定したまま**エンジンを回し、操作を 1 つずつ 4 秒入れて、回る部品 1 つずつの回転数と、プロペラの推力を読む(機体は動かない) |
| `raw` | static に続けて、④ 固定を外して 12 ブロック上がり、高さを 10 秒保つ。⑤ `ahead` を速さが落ち着くまで。⑥ 切って、止まるまで。⑦ `astern`。⑧ 最高の速さから `astern` で止める。⑨ `right`、切、`left`、切。⑩ `ahead_slow`、`right_slow`(型にあれば)。そして、測った値から、自動操縦の数字(`handling`)を決める |
| `all` | raw に続けて、⑪ 進みながら `ahead_right`・`ahead_left`、巡航中の短い押し。⑫ **空路 MOD の自動操縦そのもの**で、80 ブロックの直進と停止、直角に曲がって 40 ブロック、90 度の旋回、3 ブロック先への位置合わせ |
| `legs` | ④ のあと、すぐ ⑫ へ。操縦の数字は、型のファイルに書いてあるまま(測り直さない)。`--leg`・`--offset` と合わせて、航路の保ち方を見る |
| `dock` | ④ のあと、連結器を確かめる(下の「連結器の確かめ」)。型に、下向きの連結器が 1 つ要る |

`raw` と `all` の終わりには、`dropDrop` が正の型だけ、レバーを固定した降下と、その後の止まり方を測ります(下の「降下の確かめ」)。引数は同じです。

## 結果の読み方

`"ok": false` のときは、`"error"` にわけがあります(型が読めない、置けないブロックがある、気嚢が認められない、など)。そこまでに測れた値は、入っています。`"notes"` は、試験場が気づいたことです。**まず `notes` を読んでください。**

| `notes` の頭 | 中身 |
| --- | --- |
| `BALANCE` | 重心が、前後か左右にずれすぎている |
| `LIFT` | 気嚢が全開でも要る熱気にほとんど届かない。12 ブロック上がって 120 秒以内に高さを保てなかった(このときは、推進の試験を飛ばす)。高さを保つレバーが高すぎる |
| `DRIVE` | 操作が、表のとおりに働いていない(どのプロペラも押していない、切でも押している、エンジンの容量を超えた、逆へ進む、逆へ回る、回らない) |
| `AUTOPILOT` | 自動操縦の課題が通らなかった(止まれない、止まった位置が 1.5 を超えてずれた、角で航路から 2.0 を超えて外れた、旋回が収まらない、位置を合わせられない) |
| `DOCK` | 連結器が 60 秒以内に結ばれなかった |
| `DROP` | 降下を始める高さを保てなかった、レバーを戻す時点まで降りなかった、または戻してから沈みすぎたか、決められた時間内に止まらなかった |
| `NOT BUILT`・`BENCH FAILURE` | 機体を作れなかった、試験場の中で失敗した |

重心と、高さを保つレバーの決まりは、FORMAT.md の「つり合いと、浮く余裕」。

単位は、長さがブロック、速さがブロック毎秒、角度が度、時間が秒です。

| 項目 | 中身 |
| --- | --- |
| `weight` | `blocks` ブロックの数(機体ブロックを含む)。`mass` 質量。`centreTowardNose`・`centreUp`・`centreToRight` 重心(機体ブロックの中心から、機首のほうへ・上へ・右舷のほうへ) |
| `balloons` | バーナーごとに、気嚢が認められたか(`seesBalloon`)、容量(`room`、m³)、設定値(`dial`) |
| `liftEstimate` | `hotAirNeededRoughly` この高さで要る熱気のおよその量(質量 × 0.85)。`hotAirAtFullLever` レバー全開で入る量(容量と設定値の小さいほう) |
| `turning` | **操作ごとの、回る部品の一覧**(1 部品 1 行)。`at` 位置(x y z)、`block`、`rpm`(符号つき)、`overstressed`(エンジンの容量を超えた)、`thrust`(プロペラだけ)。**`thrust` が正なら、そのプロペラは機体を `facing` の反対向きへ押し、負なら `facing` の向きへ押します。** 機械のつなぎ間違い(回っていない、逆に回る、切っても回る)は、ここで分かります。長いので、見たい操作だけを取り出して読みます |
| `turningSummary` | 操作ごとの、回っている部品の数(`partsTurning`)、プロペラの数(`propellers`)、推力の大きさの合計(`thrustOfAllPropellersAddedUp`) |
| `climb` | `secondsUntilItFliesOff` 12 ブロック上の高さの近く(下 0.5〜上 1.75 ブロック、上下の速さ 毎秒 0.6 未満)に入るまでの秒数。**空路 MOD は、ここで航路を飛び始めます**(行き過ぎが抜けるのは、飛びながら。熱気はゆっくり抜けるので、行き過ぎが抜けるまで待つと 30 秒ほど掛かる)。`secondsUntilThere` 誤差 0.5・上下の速さ 0.35 以内に落ち着くまで。`overshoot` 行き過ぎ(**1.75 を超えると、航路の筒の天井に近すぎるので、落ちてくるまで待たされます**)。`targetRaisedPerSecond` 目標を上げた速さ(型の `handling.climbRate`)。`secondsHeightLever` 1 秒ごとの [秒, 上がった高さ, バーナーのレバー] |
| `hover` | `hoverLever` 高さを保っているときのレバーの平均。`meanHeightError`・`heightSwing` 高さの誤差と揺れ。`meanNoseUp`・`noseUpFrom`・`noseUpTo` その 10 秒の間の、機首の上がり(度。**機首が下がっていれば負**。重心が、浮く力の中心より前にあると、機首が下がる。3 つの型では、重心が機首のほうへ 0.135 で −6.2 度(小枝号)、−0.189 で +5.2 度(雲中号)、−0.168 で +2.6 度(大凪号)。傾く向きは重心のずれのとおりだが、ずれ 1 ブロックあたりの傾きは型で違う(約 46・28・16 度)。**2 度以内を目指す**(3 つの型は、どれもまだ超えている))。`hotAir`・`room` そのときの熱気と容量。`benchAir` そこの気圧。`thinnestAir` バーナーを全開にし、設定値も上げきったとき(500 × バーナーの数 か、容量の、小さいほう)に支えられる一番薄い気圧(`benchAir` × `hotAir` ÷ その熱気)。この 2 つは `handling` にも書かれます |
| `ahead` | `topSpeed` 最高の速さ。`secondsTo63Percent`・`secondsTo90Percent` 立ち上がり。`seconds`・`settled` 測った長さと、速さが落ち着いたか(60 秒で打ち切る)。`largestNoseUpOrDown` 前後の傾きの最大、`noseUpAtTheEnd` 巡航中の傾き(正が機首上げ)。`largestHeightError` 高さの乱れ。`turnedMeanwhile` 勝手に回った角度(左右のつり合い)。`secondsSpeedNoseUp` 1 秒ごとの [秒, 速さ, 機首上げ] |
| `coast` | 推進を切ってから止まるまでの距離(`distance`)と時間(`seconds`)、切ったときの速さ(`fromSpeed`) |
| `astern` | 後進の最高の速さ |
| `brake` | 最高の速さから `astern` を入れて、前への動きが止まるまでの距離と時間、そのときの前後の傾き |
| `right` / `left` | `degreesPerSecond` その場の旋回の速さ(右が正)。`movedMeanwhile` その間に動いてしまった距離(小さいほど「その場」)。`largestTilt` 傾き。`turnsOnAfterDrivesOff`・`secondsUntilItStops` 切ってから回り続ける角度と時間 |
| `aheadSlow` / `rightSlow` | 弱い操作の、最高の速さ・回る速さ(型に `_slow` があるときだけ) |
| `aheadRight` / `aheadLeft` | 進みながらの旋回の速さ(右が正)と、そのときの前進の速さ |
| `gentlePush` | **巡航の速さで、`ahead_right` を 6 ティックだけ押して、`ahead` に戻したとき**(速い機体の自動操縦は、これで向きを保ちます)。`turnedInTheEnd` 最後に回った角度(右が正)、`turnedDuringThePush` 押している間に回った角度、`asDegreesPerSecond` 押した長さあたりに直した回る速さ(= 最後に回った角度 ÷ 6 × 20。**大きいほど、短い押しで向きが直る**)、`secondsTheTurningCarriesOn` 押し終わったあと、回り続ける長さ(秒。**短いほど、収まりが早い**)、`speedAhead` そのときの前進の速さ |
| `handling` | 測った値から決めた、自動操縦の数字。型のファイルの `handling` に、このまま書き写します。試験場が書かない欄は、FORMAT.md の「`handling`」 |
| `autopilot.leg` | 80 ブロックの直進。`seconds` 掛かった時間、`stoppedThisFarFromThePoint` 止まった位置の誤差(**1.5 以内**)、`wentPastThePointBy` 行き過ぎ、`largestDistanceFromTheLine` 航路からの横ずれ、`largestTilt` 傾き、`furtherTries` 寄せ直した回数、`cameToRest` 止まれたか(1/0) |
| `autopilot.corner` | 止まった所から、**右へ直角に曲がって 40 ブロック**(航路の途中の地点と同じ)。`seconds` 全部の時間、`secondsUntilUnderWay` 向きを変えて進み始めるまで、`largestDistanceFromTheLine` 曲がった先の航路からの横ずれ(**2.0 以内**。航路の筒の、左右の余裕)、`stoppedThisFarFromThePoint`(1.5 以内)、傾き、止まれたか |
| `autopilot.turn` | 右へ 90 度。掛かった時間、向きの誤差、その間に動いた距離、収まったか |
| `autopilot.place` | 向きを保ったまま、3 ブロック先の点の真上へ。掛かった時間、誤差、合わせられたか(`placed`。前後・左右とも 0.2 以内) |
| `leverWrites` | レバーを書いた回数 |

### 降下の確かめ

高さを保ったところから、さらに 12 ブロック上がり(床から 24 ブロック)、床より 4 ブロック高い所を着く高さとして降ります。飛行と同じように `dropDrop` だけバーナーのレバーを下げて固定し、`dropUntil` と `dropLeadSeconds` で決まる所で、高さを保つ操縦に戻します。戻したときは飛行と同じ目標(まだ沈む分の下)を置き、そこからさらにどれだけ沈むかを測ります。

| 項目 | 中身 |
| --- | --- |
| `drop` | `lever` 固定したレバーの値。`seconds`・`blocks` 固定して降りた時間と高さ。`dropSpeed` その間の平均の速さ。`peakDownSpeed` 最も速いときの下向きの速さ。`downSpeedAtHandoff`・`remainingAtHandoff` 高さを保つ操縦に戻したときの下向きの速さと残りの高さ。`reachedHandoff` 30 秒以内に戻す所まで来たか(1/0) |
| `drop.brake` | `seconds` 沈む速さが毎秒 0.35 未満に収まるまでの秒数。`sank` さらに沈んだ高さ。`lowestAboveGoal` 一番低いときに残った高さ。`settled` 止まれたか(1/0)。`secondsOfTravelAfterHandoff` さらに沈んだ高さを、戻したときの速さで割った秒数(`dropLeadSeconds` を決める目安) |

着く高さより上で止まれたときは、測った平均の速さを `handling.dropSpeed` に書きます。残りの高さが足りなければ、`dropLeadSeconds` や `dropUntil` を大きくするか、`dropDrop` を小さくして測り直します。

### 連結器の確かめ(`dock`)

高さを保っている機体の、下向きの連結器の真下 4 ブロックに、世界の側の上向きの連結器を置き、両方に信号を入れます(機体の側は、連結器の機首側の隣にレッドストーンブロックを置いて入れます。型のレバーは使いません)。そこから、ゆっくり 1.5 ブロックまで下げて、結ばれるのを待ちます。

| 項目 | 中身 |
| --- | --- |
| `dockSetup` | 機体の連結器と世界の連結器の位置、そのときの向き |
| `dockPull` | `locked` 結ばれたか(1/0)。`secondsUntilExtended`・`secondsUntilTheOtherWasFound`・`secondsUntilLocked` 伸びるまで・相手を見つけるまで・結ばれるまで。`wentDown` 下がった高さ。`turnedToLock` 結ばれるまでに回った角度。`tilt` 傾き |
| `dockHang` | 結ばれたまま、推進とバーナーを切って 10 秒。`stillLocked` 結ばれたままか、`sankMeanwhile`・`lowestMeanwhile` 沈んだ高さ、`movedSideways` 横に動いた距離、`hotAirLeft` 残った熱気 |
| `dockRelease` | 世界の側の信号を切って 20 秒。`letGo` 外れたか、`secondsUntilFree` 外れるまで、`lowestAfterwards` そのあと沈んだ高さ、`heightErrorAtTheEnd` 高さの誤差 |

## 比べる相手

MOD に入っている 3 つの型の、型のファイルに書いてある値です。`handling` の数字は、試験場が次の測定値から決めたものです: `topSpeed` は `ahead.topSpeed`、`coastSeconds` は `coast` の距離 ÷ 切ったときの速さ、`slowSpeed` は `aheadSlow.topSpeed`、`slowTurnRate` は `rightSlow.degreesPerSecond`、`hoverLever` は `hover.hoverLever`、`climbSpeed` は 12 ÷ `climb.secondsUntilItFliesOff`。

| 項目 | 小枝号 | 雲中号 | 大凪号 |
| --- | --- | --- | --- |
| ブロックの数(機体ブロックを除く) | 189 | 383 | 698 |
| エンジン | 1 台 | 2 台 | 4 台 |
| バーナーの設定値 `value` | 125 | 210 | 400 |
| 荷室 | 樽 1 | ラック 8 | ラック 16 |
| `handling.hoverLever` | 5.56 | 7.425 | 7.735 |
| `handling.topSpeed` | 7.381 | 4.265 | 8.162 |
| `handling.coastSeconds` | 2.572 | 3.952 | 4.025 |
| `handling.slowSpeed` | 1.834 | 2.173 | 1.526 |
| `handling.slowTurnRate` | 36.378 | 19.978 | 10.576 |
| `handling.gentleTurnRate` | 24.686 | 7.012 | 14.275 |
| `handling.turnCoastSeconds` | 2.245 | 2.156 | 2.466 |
| `handling.climbSpeed` | 1.086 | 1.148 | 1.111 |
| `handling.pointSeconds`(航路の地点 1 つで、止まって向きを変えて進み始めるのに掛かる秒数) | 17.43 | 22.672 | 42.099 |
| `handling.alignSeconds`(発着場の上の位置合わせに掛かる秒数) | 31.85 | 37.35 | 40.05 |
| `handling.benchAir` | 0.8049 | 0.803 | 0.8021 |
| `handling.thinnestAir` | 0.3051 | 0.3888 | 0.3282 |

## 試験場が見ていないこと

- 市民が実際に歩いて乗り降りできるか、荷を積み下ろしできるか(確かめ方は、FORMAT.md の「確かめ方」)。
- 降下の最後から着陸までと、発着場の上での向き合わせ(自動操縦の旋回と位置合わせの組み合わせなので、`autopilot.turn`・`autopilot.place` が目安になります)。
- 型の `docks` のレバーで連結器がつながるか、発着場の床の穴や泊地の桟橋と位置が合うか(`dock` は、連結器そのものの働きだけを見ます)。
- 高い所での浮く余裕。試験場の高さは y = 112 あたりだけです。上がれる高さは、`hover.thinnestAir` から計算で出します(気圧が「`thinnestAir` ÷ 0.9」になる高さ。FORMAT.md の「つり合いと、浮く余裕」)。実際に上限まで上がってはいません。
- 建築家が 1 ブロックずつ建てられるか。
