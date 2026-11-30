# Aruno-Result code51 checkpoint

Status: PUBLISHED_VERIFIED
Target: versionCode 51 / versionName 0.1.50
Change: the 2026-11-30 detailed review follow-up release. All in-app
screens now use the bundled Corporate-Logo-Rounded-Bold font (previously
only the widget did), the font is subset to the characters the UI can
display (APK about 3.2 MB -> about 1.45 MB), lightweight display settings
save without the full backup transaction, a corrupt loss row is isolated
per row instead of blanking the whole month, the daily total gains a
configurable size (60-140%) and bold on/off, all color settings use a
palette, and PayFetch failures name the stage that failed. The full
change list is recorded in the PR #71 description and in
android-widget/releases/manifest.json ("changes").

## Exact behavior

- BundledFont applies the bundled typeface to every activity view tree,
  dialog and spinner row (Settings, Management, Backup, PayFetch and the
  widget configuration screens). Widget rendering already used it.
- scripts/subset-font.py regenerates the subset font (fixed UI strings,
  ASCII, Latin-1, symbols, kana, enclosed CJK, fullwidth forms, joyo and
  jinmeiyo kanji). Glyph advances of retained characters are unchanged;
  a missing character falls back per-glyph to the system font.
- BackupFormat.lightKey marks display-only keys (calendar.* plus the
  new dailyTotalScalePct / dailyTotalBold). BackupCoordinator.commit
  takes the light path only when lightOnly(old, next) proves no heavy
  key changed; revenue, goal, connection and credential saves keep the
  verified transaction unchanged, and the restore format is untouched.
- RevenueManager.validLossRow / lossExcludedCount isolate a corrupt
  loss row for display; the management screen shows the excluded count.
  Save-time validation strictness is unchanged.
- CI is split into checks -> native-android17; scripts/test.sh runs the
  full local suite (fast + extended); artifact names derive from the
  manifest version; scripts/release-metadata.py generates the manifest
  core fields and the release record from the signed APK.

## Tests

- Local: fast suite all pass; extended suite all pass (BackupFormatTest
  18, build, android test APKs, four python fault-injection suites).
  RevenueHttpTest timing checks cannot run in the local sandbox (no
  loopback) and passed in the CI checks job instead.
- CI run 46355221734 on PR #71: checks job succeeded. The native job
  failed on the pre-existing assertion "full previous lap remains
  visible" in nativeTextLayout at the 65dp test height: on the last day
  of a month the target marker clamps to the right edge and crosses the
  checked pixel. The failure reproduces on unmodified main, is unrelated
  to the code51 changes, and a physical-device screenshot from the user
  confirmed the marker renders correctly at real sizes. Fixing that
  test-side month-end weakness is deferred to a later change.
- Version bumped in both places that carry it: app/build.gradle and
  app/src/main/AndroidManifest.xml (51 / 0.1.50).

## Validation and release

Existing-signer restoration (primary and backup), signing and the
official code50-to-51 upgrade/data-retention verification succeeded in
ops run 46363708785 (upgrade job on attempt #2; attempt #1 failed when
the emulator's Pixel Launcher ANR dialog covered the settings screen and
the hierarchy reader, by design, does not dismiss an app ANR — the
screenshot behind the dialog showed the code51 settings screen rendered
correctly with the fixture data preserved). Signed APK SHA-256
c66657071ea3770a8204fcfa2c5f5ee5bb444da027e81ff6abb4ca9c28ec8142,
1,449,623 bytes, certificate unchanged
(8495f4b4b508ca5b24c2b7fd714b21963f5b1c0275659f434e3e0d9e239c6730).
Source commit 488472c2ef91b36edf2876cb29844629ffa411eb (PR #71 merge).
Publication metadata is registered in the publication PR. Publication completed: PR #72 merged to main as f38196725c6db17beadc9095bee47b9fd0c9ee13. Both origins (Cloudflare Workers and GitHub Pages) were re-fetched and serve code51 with the identical APK SHA-256 and bytes; the code50 APK is retained. Details are recorded in releases/aruno-result-code51-release-evidence.json.
Pixel 10 physical acceptance remains separate and unconfirmed.

## Remaining gates

- Pixel 10 physical-device check (separate item).
- Deferred cleanups: unused SyncOverlay class and 16 unreferenced
  layouts (no behavior impact), and the nativeTextLayout month-end
  test weakness noted above.
