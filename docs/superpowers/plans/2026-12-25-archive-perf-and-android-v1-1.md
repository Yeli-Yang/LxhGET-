# LxhGET- Multi-Year Solar-Term Archive, Web Performance & Android v1.1.0 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Enable 2016–2030+ solar-term-year archiving with instant year switching, multi-layer Web & build performance optimizations, and Android `v1.1.0` (Liquid Glass dialog redesign, Xiaomi hibernation/dot fix, year switcher, and SHA-256-verified in-app APK updater).

**Architecture:** `/v1/manifest.json` stays `schema_version: 1` and lightweight (rolling 24 recent issues + optional `archive_years[]` index + optional per-issue precomputed `palette`). Historical solar-term years (`立春 → 次年大寒`) emit content-hashed immutable `/v1/years/<year>.<sha8>.json` files cached for 1 year via Cloudflare `_headers` `! Cache-Control`. Web and Android both default to `近一年` and lazily fetch & cache year archives when `archive_years.length >= 2`.

**Tech Stack:** JSON Schema (Draft 2020-12), Python 3.12 + Pillow + pytest, TypeScript + Vite + Vitest, Kotlin + AndroidX + OkHttp + Coil + JUnit 4 + MockWebServer.

**Spec:** `docs/superpowers/specs/2026-12-25-multi-year-archive-and-perf-design.md`

## Global Constraints
- Public repo `c:\Antigravity\LxhGET-` MUST remain free of official artwork, `qa_*`, `.cache`, secrets, and keystores (`lxh-tool check-hygiene --repo .` exit 0).
- `/v1/manifest.json` MUST remain `schema_version: 1` and 100% backward-compatible with Android v1.0.0.
- Year switcher bar (`近一年 | 2026 | 2025 | …`) MUST stay hidden when `archive_years.length < 2` and appear automatically when `>= 2`.
- Desktop (`1440×900`, `1280×720`) and mobile (`390×844`, `360×740`, `375×667`) Web home views MUST stay strictly zero-vertical-scrollbar both with and without the year bar.
- Android `v1.1.0` Release APK MUST stay `< 5 MB`, allow `REQUEST_INSTALL_PACKAGES`, and remain strictly free of storage, location, and GMS/FCM permissions.

## Review Focus
- **Year boundary edge case (`2027-01-05 xiaohan`, `2027-01-20 dahan`, `2027-02-04 lichun`)**: Jan `xiaohan`/`dahan` MUST group into solar-term year `2026` (never `2027`), and `lichun` opens `2027` identically in Python and TypeScript.
- **Incomplete historical year (e.g., 2016 with 3 issues)**: Historical year view MUST render ONLY published issues in `立春..大寒` order with zero empty placeholders, and switching years when current `term_key` is missing MUST fall back cleanly to the target year's latest issue.
- **Rapid year clicking & invalid `#/year/9999` hash**: Monotonic request token MUST discard stale async year fetches, and unknown/invalid year hashes MUST fall back calmly to `近一年` without throwing.
- **Corrupted `localStorage` manifest cache or tampered year JSON**: Invalid cached JSON MUST be silently discarded and refetched; tampered `/v1/years/*.json` or APK SHA-256 mismatch MUST be rejected (never applied or installed).
- **Xiaomi HyperOS hibernation & unknown-sources install resume**: Xiaomi/OEM ROMs MUST NOT show the broken AOSP hibernation row or permanent yellow dot; Android `v1.1.0` in-app updater MUST verify APK SHA-256 before launching `FileProvider` install and resume automatically after granting unknown-sources permission.

---

### Task 1: Data Schemas, Project Config & Cloudflare `_headers`
**Files:**
- Modify: `schema/project-config.schema.json`, `config/project.config.json`, `schema/manifest.schema.json`, `web/public/_headers`
- Create: `schema/year-archive.schema.json`

- [ ] Add optional `archive_all_years` and `year_grouping` to `schema/project-config.schema.json` and enable both in `config/project.config.json`.
- [ ] Add optional `archive_years[]` and optional per-issue `palette` to `schema/manifest.schema.json`.
- [ ] Create `schema/year-archive.schema.json` for deterministic `/v1/years/<year>.<sha8>.json` payloads.
- [ ] Add `/v1/years/*` with `! Cache-Control` + `Cache-Control: public, max-age=31536000, immutable` in `web/public/_headers`.

---

### Task 2: Python CLI Multi-Year Archive, Palette Precomputation, Variant Cache & Verify Gate
**Files:**
- Create: `tools/lxh_tool/palette.py`
- Modify: `tools/lxh_tool/schedule.py`, `tools/lxh_tool/stage.py`, `tools/lxh_tool/verify.py`, `docs/HERMES_RUNBOOK.md`
- Test: `tools/tests/test_schedule.py`, `tools/tests/test_stage_and_verify.py`

- [ ] **RED**: Add failing tests covering `solar_term_year_for_issue` / `current_solar_term_year`, `extract_palette_from_image`, multi-year deterministic `/v1/years/<year>.<sha8>.json` staging, rolling feed `term_key` dedup, `<private>/.cache/variants/` cache hits, and `verify_dist` year-archive & `.cache`-leak & 20,000-file checks.
- [ ] **GREEN**: Implement `palette.py`, `schedule.py` helpers, `stage.py` archive + variant cache, `verify.py` full multi-year checks, and update `docs/HERMES_RUNBOOK.md`.
- [ ] **VERIFY**: Run `tools\.venv\Scripts\python.exe -m pytest tools/tests -v` (all pass).

---

### Task 3: Web Data Protocol, SWR Cache & Solar-Term Year Slot Engine
**Files:**
- Modify: `web/src/api.ts`, `web/src/solarTerms.ts`
- Test: `web/src/__tests__/api.test.ts`, `web/src/__tests__/solarTerms.test.ts`

- [ ] **RED**: Add failing tests for `parseManifest` (`archive_years`, `palette`), `parseYearArchive`, `loadCachedManifest` corruption fallback, `getCurrentSolarTermYear`, `buildRecentSolarSlots`, `buildYearSolarSlots` (current year vs incomplete historical year), and `findPreferredSlotIndex` cross-year `term_key` preservation.
- [ ] **GREEN**: Implement `api.ts` and `solarTerms.ts` upgrades cleanly.
- [ ] **VERIFY**: Run `npm --prefix web test` (all pass).

---

### Task 4: Web Year Switcher (Approach B) & 4-Layer Render/Load Optimization
**Files:**
- Modify: `web/index.html`, `web/src/main.ts`, `web/src/carousel.ts`, `web/src/render.ts`, `web/src/styles.css`
- Test: `web/src/__tests__/carousel.test.ts`

- [ ] **RED**: Add failing carousel tests verifying far off-screen slots (`|d| > 2.3`) do not fetch images prematurely, center card gets `fetchPriority = 'high'`, and neighbor `display.jpg` waits for center readiness.
- [ ] **GREEN**:
  - Add manifest `<link rel="preload">` in `web/index.html`, SWR instant boot + cold skeleton in `web/src/main.ts` & `web/src/render.ts`.
  - Implement priority-gated image loading in `web/src/carousel.ts`.
  - Add `#/year/YYYY` routing, Liquid Glass `.year-switcher` (`archive_years.length >= 2`), monotonic race guard, `term_key` preservation, and precomputed `palette` fast-path in `web/src/render.ts`.
  - Replace `.ambient-orb` `filter: blur(82px)` with zero-filter multi-stop radial gradients, add `contain: layout style`, and wire `--year-bar-h` height budget in `web/src/styles.css`.
- [ ] **VERIFY**: Run `npm --prefix web test && npm --prefix web run build` and live multi-viewport browser verification (`1440×900`, `1280×720`, `390×844`, `360×740`, `375×667`).

---

### Task 5: Android `v1.1.0` Data Layer, Xiaomi Keep-Alive Fix & Verified In-App Updater
**Files:**
- Modify: `android/app/build.gradle.kts`, `android/app/src/main/AndroidManifest.xml`, `.github/workflows/ci.yml`, `android/app/src/main/java/cn/yeliyang/lxhwallpaper/data/ManifestModels.kt`, `android/app/src/main/java/cn/yeliyang/lxhwallpaper/data/ManifestRepository.kt`, `android/app/src/main/java/cn/yeliyang/lxhwallpaper/wallpaper/KeepAliveHelper.kt`, `android/app/src/main/java/cn/yeliyang/lxhwallpaper/LxhApp.kt`
- Create: `android/app/src/main/res/xml/file_paths.xml`, `android/app/src/main/java/cn/yeliyang/lxhwallpaper/data/AppUpdater.kt`
- Test: `android/app/src/test/java/cn/yeliyang/lxhwallpaper/ManifestParserTest.kt`, `android/app/src/test/java/cn/yeliyang/lxhwallpaper/KeepAliveHelperTest.kt`, `android/app/src/test/java/cn/yeliyang/lxhwallpaper/AppUpdaterTest.kt`

- [ ] **RED**: Add JUnit tests for `archive_years` & `palette` parsing, `fetchYearArchive` caching/validation, Xiaomi/OEM hibernation exemption (`shouldShowHibernationStep == false`), and `AppUpdater` progress + SHA-256 pass/tamper rejection + size limit.
- [ ] **GREEN**: Implement `ManifestModels`, `ManifestRepository`, `KeepAliveHelper`, `AppUpdater`, `FileProvider` + `REQUEST_INSTALL_PACKAGES`, `versionCode = 2` / `versionName = "1.1.0"`, and update `.github/workflows/ci.yml`.
- [ ] **VERIFY**: Run Android unit tests + lint (`.\gradlew.bat testDebugUnitTest lintDebug --no-daemon`).

---

### Task 6: Android `v1.1.0` Liquid Glass Dialog Redesign, Year Switcher & In-App Update UI
**Files:**
- Modify: `android/app/src/main/java/cn/yeliyang/lxhwallpaper/ui/LiquidGlassViewHelper.kt`, `OnboardingDialogFragment.kt`, `SettingsBottomSheet.kt`, `IssueDetailBottomSheet.kt`, `MainActivity.kt`, `android/app/src/main/res/layout/activity_main.xml`, `dialog_onboarding.xml`, `sheet_settings.xml`, `sheet_issue_detail.xml`

- [ ] Redesign `OnboardingDialogFragment` with custom rounded translucent glass `Dialog` window (enabling real Android 12+ cross-window blur), translucent inner cards (replacing opaque `palette.bg`), and OEM-aware hibernation row hiding.
- [ ] Redesign `SettingsBottomSheet` & `IssueDetailBottomSheet` with translucent glass cards, status pills, responsive `440dp` full-poster detail preview, and in-settings update check row.
- [ ] Remove permanent unexplained `settingsDot` from `MainActivity` top bar; add horizontal Liquid Glass year-switcher pills above `galleryRecycler` (hidden when `< 2` years); wire `AppUpdater` progress bar + `ACTION_MANAGE_UNKNOWN_APP_SOURCES` auto-resume into `updateBanner` and `SettingsBottomSheet`; apply `issue.palette` immediately before Coil decode.

---

### Task 7: End-to-End Verification, Signed `v1.1.0` Release APK, Hygiene & Push
- [ ] Full Python `pytest`, Web `vitest` + `vite build`, multi-year browser verification, and `lxh-tool check-hygiene --repo .`.
- [ ] Compile Android `v1.1.0` Release APK, align & sign offline into `C:\Antigravity\LxhGET-private\releases\lxh-wallpaper-1.1.0.apk`, verify v2/v3 certs + `< 5 MB` + permissions, update `release.json`, and run `lxh-tool stage` + `verify` drill.
- [ ] Commit & push all repo changes to `origin/main`, confirm GitHub Actions CI green, and update local `lxhget-android-release` skill for `REQUEST_INSTALL_PACKAGES`.
