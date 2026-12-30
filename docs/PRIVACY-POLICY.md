# Mammut Privacy Policy

Last updated: December 30, 2026

Mammut is an open-source (GPL-3.0) Android client for Mastodon and compatible fediverse servers, maintained by Jason Crabtree (`https://github.com/jcrabapple/mammut`).

## Summary

Mammut does not run ads, analytics SDKs, crash-reporting trackers, or user profiling. Because it is a federated social client, data you create or load is exchanged directly with the server(s) you sign in to and any optional services you enable.

## Data handled by the app

### 1. Your Mastodon / fediverse server
When you sign in, Mammut communicates directly with the Mastodon instance you choose using OAuth. Your account credentials/tokens, timelines, posts, media, direct messages, notifications, and settings are sent between your device and your chosen server, and are governed by that server's own privacy policy.

### 2. Local on-device storage
Account tokens, cached timelines, drafts (including attached media), filters, reading state, and preferences are stored locally on your device. Android cloud/device backup is disabled (`android:allowBackup="false"`). Explicit settings export files exclude API keys.

### 3. Translation (Mammut Translate)
By default, when you translate a post that is untagged, tagged with your own language, or when your server's built-in translator fails, Mammut sends the post text and language code to **Mammut Translate** (`https://translate.snakepit.us`), a self-hosted LibreTranslate instance operated by the maintainer, strictly to return the translation. No account ID or advertising ID is included. You can point Mammut at your own LibreTranslate instance or disable fallback translation in **Settings → Translation**.

### 4. Optional user-configured services
These features are off by default and only transmit data if you configure them:
- **AI alt text generation:** sends an image attachment and prompt directly to the OpenAI-compatible HTTPS endpoint you configure, using your own API key (stored only on-device).
- **Read-later links:** sends selected URLs/post metadata directly to the service you configure (Linkding, Karakeep, Linkwarden, Wallabag, Raindrop.io, Readwise Reader, or custom HTTPS webhook).
- **FediScrobble:** fetches public listening status for profiles/posts when enabled.
- **UnifiedPush notifications:** if you register a UnifiedPush distributor (for example, ntfy), push payloads are routed through the distributor you choose.

### 5. Permissions and foreground service
- **Internet:** connect to your fediverse server and optional services.
- **Notifications (`POST_NOTIFICATIONS`):** display push and audio playback notifications.
- **Foreground service (`FOREGROUND_SERVICE_MEDIA_PLAYBACK`):** keep audio attachments from posts playing in the background with media notification controls.
- **Storage (Android 9 and lower only):** save images or attachments to device storage.

## Account deletion and data requests

Mammut does not operate central user accounts. To delete your Mastodon account or request data deletion, use your home server's account settings or contact your server administrator. You can remove an account from Mammut at any time inside the app (which clears its local session and tokens), or uninstall the app to remove all locally stored data.

## Children's privacy

Mammut is not directed at children under 13.

## Contact

Jason Crabtree  
Email: `jason@pixelmarkweb.com`  
Source & issues: https://github.com/jcrabapple/mammut/issues
