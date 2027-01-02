# Blood port — experimental migration

## Source baseline

- Repository: `toxictrace/Supernova`
- Source branch: `integration/upstream-v0.3.0`
- Baseline commit: `c2b41c54ad65f00875e3e60347043cba0fa220cd`
- Experimental branch: `experiment/blood-port`

The source tree contains 748 files: 475 Kotlin files, 4 AIDL files, and 265 Android/resource files (the latter count includes XML and image/font assets). This is a full Android launcher, not a standalone UI demo.

## Goal

Move as much application code as is technically practical to Blood. Keep the existing Kotlin implementation as the behavioral reference until equivalent Blood functionality is implemented and tested. Do not delete or replace working Kotlin code in bulk.

The intended end state is:
- Blood owns the application/domain logic, state transitions, data transformations, search/ranking, layout and gesture calculations, persistence rules, and as much of the rendered UI as the Android host permits.
- Android-specific integration remains a deliberately thin host/adapter layer only where Android framework contracts require it (HOME role and activities, package/shortcut/widget APIs, permissions, wallpaper, notifications, accessibility, lifecycle, Binder/AIDL, and platform services).
- The Google Discover integration and the separate Companion app remain functional throughout the migration.

## Android integration findings

The current Blood repository includes `ui.android`: a native Android surface driver based on `ANativeActivity`, a C23 host, JNI text rendering, and an optional Java `BloodView` embedding path. Its documented Android embedding requires a Java Activity/View host for the embedded-view path. This is useful infrastructure, but it is not a drop-in replacement for Android's launcher APIs or the existing AIDL/Binder contracts.

Before selecting the final host architecture, build a minimal Android proof of concept against the project's actual minSdk (28) and target/compile SDK configuration. Verify native library loading, rendering, input, text/IME, accessibility, activity recreation, process death, and ABI packaging.

## Migration order

1. **Build/toolchain proof:** pin a Blood compiler version; add a reproducible native Android build; prove arm64-v8a packaging and loading from the existing Android app.
2. **Pure logic:** port isolated Kotlin code with no Android dependencies (geometry, sorting, ranking, reducers, parsers, model transformations). Keep fixtures and compare outputs against Kotlin tests.
3. **State and data layer:** port domain models and state transitions; define stable serialization and migration compatibility before changing persisted formats. Preserve existing user data and backup compatibility.
4. **Platform boundary:** define narrow Blood-facing interfaces for PackageManager, intents, shortcuts, widgets, wallpaper, notifications, permissions, accessibility, and Binder. Keep Android glue minimal and explicit.
5. **Discover/Companion:** port the bridge state machine and recovery logic only after mapping all AIDL transactions, lifecycle assumptions, package visibility, and restart behavior. Preserve the current protocol unless compatibility tests prove a safe change.
6. **UI and interaction:** port reusable view/layout/gesture logic, then progressively replace screens and custom rendering. Compare behavior on-device at each step.
7. **Removal of Kotlin:** only remove a Kotlin implementation after its Blood replacement passes unit, instrumentation, upgrade/restore, and on-device regression tests.

## Non-negotiable compatibility requirements

- Do not modify `integration/upstream-v0.3.0` as part of this experiment.
- Keep the existing package IDs and externally visible Android component names unless a separately tested migration requires otherwise.
- Preserve launcher role behavior, widgets, shortcuts, app search, icon packs, settings, backups/restores, language selection, permissions, and accessibility.
- Preserve AIDL transaction order and wire compatibility for the Google Discover bridge and Companion.
- Do not change signing configuration, release keys, or user-data formats as an incidental part of the port.
- Every ported subsystem must have tests or a documented device-level verification procedure.

## Status

- [x] Create isolated branch from the requested source branch.
- [x] Inspect Gradle modules and Android integration surface.
- [x] Confirm the upstream Blood project has an Android UI host/embedding path.
- [x] Pin the first Blood toolchain to v0.0.30.
- [x] Port the pure home-swipe classifier to Blood with parity tests.
- [x] Add an arm64-v8a JNI adapter and Gradle native-library build task; retain Kotlin as a test/device fallback.
- [x] Add an isolated GitHub Actions workflow for the experimental branch.
- [x] Verify Blood checks/tests and produce the first debug APK in GitHub Actions; user confirmed it installs and launches.
- [x] Produce release APKs with isolated Blood application IDs and version labels.
- [x] Restore the repository release keystore in CI, verify both APK signatures, and publish build artifacts.
- [ ] Run JNI behavior and launcher gesture regression tests on a device.
- [ ] Compare the Blood launcher certificate fingerprint with the installed original launcher before testing any in-place update.

This document records the migration strategy; it does not claim that the application has already been ported or that an Android APK has been built.


## Iteration 1 — home swipe classifier

The first migrated subsystem is the pure home-swipe classifier. The Blood implementation preserves the Kotlin decision rules (vertical priority, distance threshold, directional bias, pager edge ownership) and exposes a small JNI ABI. The existing Kotlin classifier remains intact as the reference and fallback when the native library is unavailable.

The launcher Gradle build now compiles the Blood package for `android-arm64` and packages `libblood_swipe.so` into the APK. R8 is instructed to keep the JNI adapter class and method names. The experimental CI workflow checks/tests the Blood package, then builds the launcher and Companion debug APKs.

This iteration is not considered complete until CI has passed and the resulting APK artifact is available. Device-level gesture verification is still required.


## Iteration 2 — grid limits

The standard and expanded desktop/drawer grid caps are now implemented in Blood and called through a dedicated JNI adapter. Kotlin retains the constants as a fallback when the native library is unavailable. Blood tests cover both standard and expanded limits.

## Release identity

The experimental launcher release uses application ID `com.supernova.launcher.blood` and version name `0.3.2-blood` (version code 33). The workflow builds optimized release variants, not debug variants. The GitHub Actions workflow restores the repository release keystore from the `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD` secrets, then verifies both release APK signatures. A local build without `local/keystore.properties` falls back to the local debug key and will not have the repository release certificate. The launcher and Companion use separate Blood application IDs so they can be installed beside their non-Blood counterparts.


## Iteration 3 — dock spread geometry

The ideal visual position formula used when spreading occupied dock slots is now implemented in Blood and called through the existing JNI adapter. Kotlin continues to own item filtering, stable rank assignment, slot rounding and offset calculation; its original formula remains the fallback when the native library is unavailable. Blood tests cover one, two and three occupied slots, including an even-capacity center.


## Iteration 4 — workspace cell-centred geometry

The normalized centre calculation used to position workspace items within their cell spans is now implemented in Blood for both axes and called through the existing JNI adapter. Kotlin keeps the original expressions as the native-library fallback. Blood tests cover one-cell and multi-cell spans. This is a narrow formula port: collision detection, grid fitting, reordering and placement policy remain in Kotlin.


## Iteration 5 — folder drag edge scrolling

The per-frame edge-band scroll amount and horizontal page-edge side decision used during folder drag are now implemented in Blood and exposed through a narrow JNI adapter. Kotlin retains the original calculation as a fallback; RecyclerView scrolling, gesture timing and page transitions remain Android/Kotlin responsibilities. Blood tests cover the neutral zone, both edge bands, saturation beyond the edge, degenerate bands and edge-side selection.


## Iteration 6 — folder drag target selection

The candidate-selection comparison for folder drag targeting is now implemented in Blood. Kotlin still collects visible RecyclerView slots, determines each row's maximum bottom edge, filters to the current page, and traverses the candidates; Blood compares row distance first, tile horizontal distance second, and adapter position as the final tie-breaker. This preserves the existing layout-aware behavior while moving the actual candidate decision across the JNI boundary. Kotlin retains the original comparison as a fallback. Blood tests cover all three ordering levels and a losing candidate.


## Iteration 7 — fast-scroll and page-indicator math

Blood now owns the numeric navigation algorithms for the fast-scroll thumb/section interpolation and the page indicator: dot settling targets, half-page animation stops, stretching edges, fit scaling, hit testing, infinite-wrap coordinates, and line-indicator positioning. Kotlin retains the Android-facing orchestration (section collection, view geometry, row construction and drawing) and exact fallback calculations. Blood parity tests cover the migrated numeric paths, including wrap boundaries and empty-scroll handling. This moves two complete mathematical layers rather than isolated helper functions; it does not claim that Android view/rendering code has moved.
