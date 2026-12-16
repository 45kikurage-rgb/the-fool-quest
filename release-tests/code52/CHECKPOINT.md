# Aruno-Result code52 checkpoint

Status: PUBLISHED_VERIFIED
Target: versionCode 52 / versionName 0.1.51
Change: coupon revenue can now be added manually, and the management
screen is reorganized. The screen shows Total (with today's target =
Coupon part + TikTok part), then Coupon (left) / TikTok (right) update
columns with aligned revenue / loss / today's-target rows, then
収支修正 (adjustment) entries per Coupon/TikTok where ＋増やす adds
revenue and －減らす records a loss by date, then 収支修正の履歴 /
月間目標を設定, then settings rows. The full change list is recorded
in the PR #73 description and in android-widget/releases/manifest.json
("changes").

## Exact behavior

- Coupon manual revenue is stored as the optional `couponManual` array
  (id/date/amount) inside nativeRevenueV1, symmetric to `losses`. The
  Ledger-derived Coupon values (coupon / couponRevenueMonthlyV1 /
  couponRevenueDailyV2) are never rewritten; manual amounts are added
  to the monthly total, daily calendar, widget gauge and goal
  progress, and Coupon losses are still subtracted once. Ledger
  refreshes and month archiving neither erase nor double-count manual
  entries; a manual-only day/month is shown as known.
- 収支修正 dialog: date + ＋増やす / －減らす + amount. 増やす saves
  as manual revenue (TikTok: existing manual entries, Coupon:
  couponManual); 減らす saves as a loss (existing losses, category
  tiktok/coupon; TikTok side keeps the former TikTok Lite loss
  handling). The old separate manual-add buttons are replaced by this
  entry.
- 収支修正の履歴 lists Total -> Coupon -> TikTok; month detail shows
  Coupon/TikTok x 増やす/減らす with edit/delete. Manual entries are
  included in backup/record counts/summary; old backups without the
  field restore unchanged, and reading never auto-adds an empty array
  (code51 -> 52 upgrade leaves existing data byte-identical).
- Corrupt manual rows are isolated per row for display with the
  excluded count shown, same as losses; save-time validation stays
  strict.
- Revenue order on the management screen is Total -> Coupon -> TikTok;
  the widget layout is unchanged.

## Tests

- Local: fast suite pass (RevenueHttpTest socket part cannot run in
  the local sandbox; passed in CI), node suite pass, full build
  (0.1.51), android test APK generation, BackupFormatTest 21 checks,
  four python fault-injection suites pass.
- CI run 49440886556 on PR #73: checks job success, native-android17
  job success. (Earlier runs in the series failed on a stale button
  label in the test, a known rapid-tap counting race also seen in
  code46, and a test-side recycled-bitmap crash; all three were
  test-side fixes with assertions kept strict.)
- Version bumped in both places that carry it: app/build.gradle and
  app/src/main/AndroidManifest.xml (52 / 0.1.51).

## Validation and release

Existing-signer restoration (primary and backup), signing and the
official code51-to-52 upgrade/data-retention verification succeeded in
ops run 49692625270 (all jobs: restore x2, unsigned, stage,
upgrade-android17). Signed APK SHA-256
cca8a7a6b6bcbb3167c43911cbe1b47597539629d0b8a927ba51d078b8586586,
1,453,719 bytes, certificate unchanged
(8495f4b4b508ca5b24c2b7fd714b21963f5b1c0275659f434e3e0d9e239c6730).
Source commit c91323b5060bb93597ca82936c9a5db0a1197d90 (PR #73 merge).
Publication metadata is registered in the publication PR. Publication completed: PR #74 merged to main as f931ed1f633d602816b1bf10fd92b0987a3ca078. Both origins (Cloudflare Workers and GitHub Pages) were re-fetched and serve code52 with the identical APK SHA-256 and bytes; the code51 APK is retained. Details are recorded in releases/aruno-result-code52-release-evidence.json.
Pixel 10 physical acceptance remains separate and unconfirmed.

## Remaining gates

- Pixel 10 physical-device check (separate item).
