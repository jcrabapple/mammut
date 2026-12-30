# Publishing Mammut to Google Play

Package ID: `app.mammut.android`  
Build target: API 36 (Android 16), AGP 8.9.1, Gradle 8.11.1, OpenJDK 17  
Current version: `1.9.6` (`versionCode 10906`)

## Remaining items before submission

1. **Store graphics — DONE (2026-12-30).** Replaced upstream Mastodon-branded `featureGraphic.png` (1024x500 RGB) and `phoneScreenshots/1.png`..`6.png` (1080x1920, 9:16) with Mammut branding and live emulator captures (`Explore`, `Conversation`, `Composer 2.0` threads, `Hashtags`, `Typeface` picker, `FAB` menu). Note: `1.png` and `2.png` feature David Revoy's *Pepper&Carrot* CC-BY webcomic from the live fediverse Explore feed.
2. **Privacy policy — STAGED (2026-12-30).** Support email set to `jason@pixelmarkweb.com`, copied to `~/projects/pixelmark-web/mammut/PRIVACY-POLICY.md`, awaiting `npx wrangler deploy` (target URL: `https://pixelmarkweb.com/mammut/PRIVACY-POLICY.md`).
3. **Confirm donation link.** `mo_donate_url` in `strings_mo.xml` points to `https://github.com/sponsors/LucasGGamerM` (Moshidon's author), matching the README. Keep donations strictly voluntary with no unlocked features to stay within Play Billing policy.
4. **Record a short foreground service demo video** showing an audio attachment from a post continuing to play in the background with notification media controls (required for `FOREGROUND_SERVICE_MEDIA_PLAYBACK`).
5. **Test Mastodon account — CREATED (2026-12-30).** `@mammut_review@dmv.community` (email `mammut-review@dmv.community`, confirmed and approved, `discoverable = false`). Password is not stored in git; paste it into Play Console's **App access** review instructions.

## Build the signed AAB

Use the `release` build type (not `githubRelease`). `GithubSelfUpdater.needSelfUpdating()` returns `false` for `release`, and `src/github` is excluded from it.

```sh
export JAVA_HOME=$HOME/.jdks/jdk-17.0.21+9
export SIGNING_STORE_FILE=/path/to/upload-keystore.jks
export SIGNING_STORE_PASSWORD=...
export SIGNING_KEY_ALIAS=key0
export SIGNING_KEY_PASSWORD=...
./gradlew :mastodon:testDebugUnitTest :mastodon:bundleRelease --console=plain
```

Output: `mastodon/build/outputs/bundle/release/mammut-release.aab` (plus `mastodon/build/outputs/mapping/release/mapping.txt` for crash deobfuscation).

You can also trigger `.github/workflows/build_and_deploy.yml` manually (`workflow_dispatch`) to build and download the signed AAB from CI using `KEYSTORE_BASE64` and `KEYSTORE_PASSWORD`.

**Signing key note:** With Play App Signing (mandatory for new apps), Google signs delivered APKs with its own key and your keystore acts as the upload key. You can reuse Mammut's existing release keystore (`9e6c898f...`) or use a fresh upload key. Either way, Play Store installs will have a different signature than GitHub APK installs and will not upgrade in place across channels.

## Play Console declarations

- **App name:** Mammut (`en-US`, Free, App)
- **Privacy policy:** hosted HTTPS URL of `docs/PRIVACY-POLICY.md`
- **Ads:** No
- **App access:** login required; provide the test Mastodon account + server domain
- **Content rating (IARC):** social networking / user-generated content
- **Target audience:** 13+ or 18+ (avoid under-13)
- **Data safety:**
  - Data collected by developer: no ads, analytics SDKs, or tracking.
  - Data shared/processed transiently: post text + language code sent to `https://translate.snakepit.us` when Mammut Translate fallback runs (user-configurable / can be turned off).
  - User content & account credentials go directly to the user's chosen Mastodon instance.
  - Data encrypted in transit: Yes (release `network_security_config.xml` forbids cleartext traffic and trusts system CAs only).
  - Data deletion: users remove accounts/data inside the app or uninstall; Mastodon account deletion is handled on the user's home instance.
- **Foreground service (`mediaPlayback`):** declared for `AudioPlayerService`; attach demo video.
- **Review notes to include:**
  - Push notifications use UnifiedPush (requires a distributor such as ntfy); dead upstream FCM receivers/permissions have been removed from the manifest.
  - In-app reporting, blocking, and content filtering are provided via Mastodon APIs for UGC compliance.

## Rollout / testing gate

- If your Play Console account is a **personal account created after November 13, 2023**, Production stays locked until you run a **Closed testing** track with at least **12 testers opted in continuously for 14 consecutive days**, then click **Apply for production** on the Dashboard (review usually takes up to 7 days).
- Upload to **Internal testing** first to review the pre-launch report (especially API 36 edge-to-edge insets and predictive back behavior).
