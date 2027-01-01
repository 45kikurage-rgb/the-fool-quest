# Aruno-Result code53 checkpoint

Status: PUBLISHED_PENDING_ORIGIN_VERIFICATION
Target: versionCode 53 / versionName 0.1.52
Source commit: 635e8001bb91050742d969dfae838e4632e11cc2
Generic release run: 53117651748 (ops aruno-result-release.yml)
Signed APK SHA-256: 1338f7552f4a3193d487474ba05e8def53104d50b7c3142b68be6a0411e58c31 (1470103 bytes)
Certificate SHA-256: 8495f4b4b508ca5b24c2b7fd714b21963f5b1c0275659f434e3e0d9e239c6730 (unchanged)

## Changes

- データの正本をCloudflare中央台帳へ一本化（端末変更時は鍵入力で復元）
- 抽出を1か所に統一し、ゲージが選択月に連動
- 履歴表の年行Coupon/TikTok逆転を修正
- カレンダーヘッダーをベースライン揃えに変更
- ゲージは実績額のみ末尾揃え表示、棒はグレースケールで0のまま

## Validation

Existing-signer restoration (primary and backup), signing and the
official code52-to-53 upgrade/data-retention verification succeeded
in the generic release run above. Origin verification result is
recorded in the ops receipt for the same run.
Pixel 10 physical acceptance remains separate and unconfirmed.
