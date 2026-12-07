# ReplyPilot AI — v1.5.1 (JDH Fashion)

A Kotlin + Jetpack Compose notification-listener auto-reply application for WhatsApp, WhatsApp Business, Facebook Messenger, Telegram and TikTok — now with a shop dashboard for JDH Fashion: Products, Orders, History (inbox) and Shop info tabs.

## Build without Android Studio

Requirements: JDK 17, Android SDK platform 35, Android build-tools 35.0.0, `curl` (or `wget`) and `unzip`.

```bash
./gradlew assembleDebug
```

The `gradlew` launcher bootstraps the pinned Gradle 8.9 distribution directly. It intentionally does not require `gradle-wrapper.jar`. The resulting APK is `app/build/outputs/apk/debug/app-debug.apk`.

Push to GitHub to run `.github/workflows/build-apk.yml`, or trigger it from Actions > Build debug APK > Run workflow. Download the `replypilot-debug-apk` artifact from the workflow run.

## Setup (working config, verified 2026-12-06)

1. Install the debug APK.
2. Open ReplyPilot AI and grant Notification Access from the permission card.
3. Add an OpenAI-compatible chat-completions endpoint, API key and model. The config that works today with a Gemini API key is:
   - API Base URL: `https://generativelanguage.googleapis.com/v1beta/openai/chat/completions`
   - Model name: `gemini-3.5-flash-lite` (type it exactly — no spaces, no `models/` prefix; the app does not trim the model name)
   - API Key: your Gemini API key (starts with `AIza...`). A Gemini key does **not** work on OpenRouter; for OpenRouter use an `sk-or-v1-...` key with `https://openrouter.ai/api/v1/chat/completions` and model `google/gemini-2.5-flash`.
4. Configure platform and group-chat switches, ignored contacts and reply delay.
5. Save settings, then enable Master automation.

## v1.5.0 — launcher icon is the JDH logo + premium graphics overhaul

**The problem (Abdullah's home-screen screenshot, 2026-12-07 08:17 Dhaka).** The app icon on the phone was the default Android robot on a red grid: `AndroidManifest.xml` had no `android:icon` / `android:roundIcon`, so the launcher showed the default. The real JDH logo (silver "JDH FASHION" wordmark in a white circle on black) was only used inside the app.

**How the icon is built — no binary file is pushed.** The GitHub snapshot push carries UTF-8 text only and rejects binary files, so no `.png` mipmap can be pushed (this is why v1.2.0 embedded the logo as Base64 in `data/LogoData.kt`). Instead, a Gradle task in `app/build.gradle.kts` generates the icon at build time:
- `generateLauncherIcon` is a proper `DefaultTask` subclass (`GenerateLauncherIconTask`, `@OutputDirectory outputDir`) registered with AGP's Variant API: `androidComponents { onVariants { variant.sources.res?.addGeneratedSourceDirectory(generateLauncherIcon, GenerateLauncherIconTask::outputDir) } }`. AGP then wires the task dependency into every consumer automatically — the earlier `sourceSets.res.srcDir` + manual `dependsOn` approach kept failing one consumer at a time (Run #14: `generate*Resources`/`map*SourceSetPaths`; Run #16: `extractDeepLinksDebug`). It reads `LogoData.kt`, extracts all quoted Base64 chunks from the `PARTS` array, joins and decodes them into the 384×384 logo PNG, then writes those raw PNG bytes into the standard launcher densities — mdpi, hdpi, xhdpi, xxhdpi, xxxhdpi — as `ic_launcher.png` **and** `ic_launcher_round.png` under `build/generated/launcher-icon/res/mipmap-<density>/`. No downscaling is done (Android scales mipmap bitmaps at runtime) and no AWT/ImageIO is used — the earlier AWT downscale version kept failing on the headless CI runner (Run #15), so the task is now plain `java.util.Base64` + `java.io` only; no new dependencies or plugins.
- The logo is a white ring + "JDH FASHION" on black with the ring nearly touching the frame edges (verified locally: the decoded PNG is a valid 384×384 image, corners black, ring intact), so it survives both the square and the round launcher masks unchanged — the same PNG is used for both icons, with no padding border.
- `AndroidManifest.xml` now sets `android:icon="@mipmap/ic_launcher"` and `android:roundIcon="@mipmap/ic_launcher_round"` on the `<application>`. The generated PNGs live under `build/` (gitignored) and are never pushed — only the task code (text) is in the repo.
- After installing, the home-screen icon changes from the Android robot to the black JDH logo. If the launcher caches the old icon, restart the phone or remove and re-add the icon.

**Graphics overhaul (built-ins only, black/silver theme kept):**
- New shared `ScreenTitle` — metallic gradient title, muted subtitle and a silver underline — now used on the Products, Orders, History and Shop screens (the Settings title uses the same gradient).
- `SectionCard` titles are metallic gradient text with a hairline glow across the top edge of the card.
- `StatCard` values are metallic gradient text (accent fading to white).
- `GradientButton` has a metallic sheen (bright on top, fading to a dark edge) and a silver shadow.
- `StatusPill` and `StockBadge` gained a thin white border for definition.
- Header card: stronger shine sweep and a silver shadow lift; bottom navigation bar has a fading silver hairline above it; "আজকের হিসাব" is gradient text.
- No functionality, labels or navigation changed; reply path, Settings screen, AI Training and listener logic untouched; all scroll-hang fixes kept.

## v1.5.1 — the phone cannot kill the app anymore (keep-alive foreground service + boot receiver)

**The problem (Abdullah's screenshots, 2026-12-07 08:52 Dhaka).** The app worked at 07:20 (live log: "লাল শার্ট একটা" → Sent order confirmation; "ক্যাশ ডেলিভারে দিবে" → Sent COD confirmation; stats 10 messages / 8 sent / 0 errors), but a new TikTok message "লাল শার্ট আছে" at 08:52 got NO reply. Listener Status showed Connected 07:11 but the last notification frozen at 07:21 (com.xiaomi.discover, total 21). So MIUI killed the listener service process after 07:21 and nothing revived it — `requestRebind()` only runs when the user OPENS the app, which he did not do between 07:21 and 08:52.

**The fix — KeepAliveService (new `service/KeepAliveService.kt`).** A foreground service with `foregroundServiceType="remoteMessaging"` (this app replies to messages via RemoteInput; the matching `FOREGROUND_SERVICE_REMOTE_MESSAGING` permission is declared). It shows ONE quiet, low-priority persistent notification — "ReplyPilot চালু আছে / অটো-রিপ্লাই সক্রিয়" with the JDH logo — tapping it opens the app. A foreground service is the highest-priority background state short of the foreground app, so MIUI cannot silently kill it the way it killed the bare listener. It returns `START_STICKY` (the system restarts it if it is killed anyway) and calls `NotificationListenerService.requestRebind()` when it starts, so a dead listener binding is revived immediately. It never touches the reply path and never blocks the listener thread.
- Started from `MainActivity` onCreate/onResume when notification access is enabled and the toggle is ON, and from `MultiAppReplyListenerService.onListenerConnected()` (best effort — a refusal is logged to the feed, the listener still works).
- New toggle in Settings → AUTOMATION CONTROLS: "ব্যাকগ্রাউন্ডে সবসময় চালু রাখুন" (default ON, new `keepAliveEnabled` setting). Saving the toggle starts/stops the service right away.
- New `service/BootReceiver.kt` + `RECEIVE_BOOT_COMPLETED`: after a phone restart (or an app update, `MY_PACKAGE_REPLACED`), the keep-alive service is started again by itself when the toggle is ON and notification access is enabled.

**Speed — verified, not changed.** The reply path processes a notification immediately on arrival: `onNotificationPosted` → `processNotification` with no delay before the AI call. The configured reply delay (default 2500 ms) applies only BEFORE SENDING (closed-hours, trained answer, AI reply). The trained-answer fast path (no API call) and the 15 s AI timeouts are unchanged, and nothing in the new keep-alive path adds delay or blocks the listener thread.

**Also in this build:** the local v1.5.0 work (launcher-icon Gradle task + graphics overhaul) is included, rebased onto the user's own `f759ccb` "Add Supabase sync" commit — its Supabase lines are preserved verbatim and untouched.

## v1.4.1 — compact header card + more beautiful graphics

**The bug, measured from Abdullah's screenshot (2026-12-06 19:18 Dhaka, v1.4.0, 720px phone).** The top header card was far too tall and the title wrapped into three lines ("JDH" / "Fas" / "hion"). The layout math on a 360dp-wide screen: card outer padding 16dp + inner padding 24dp + 120dp logo box + 20dp gap + 48dp gear button left the title column only **~92dp** wide, while "JDH Fashion" at headlineLarge (32sp, 1.5sp letter spacing) needs ~175dp. The card itself was ~200dp tall (120dp logo + 48dp inner padding + 32dp outer padding) — about half the screen.

**Fixes (all measured, same 360dp screen):**
- Logo 96dp → **60dp** (in a 76dp box; the pulse ring peaks at 1.22× = 73dp, so it still fits), glow shadow 28dp → 12dp, subtler shine sweep (alpha 0.10 → 0.07).
- Card paddings: outer 16dp → 12dp horizontal / 8dp vertical, inner 24dp → 14dp horizontal / 12dp vertical, corners 28dp → 20dp.
- Title 32sp → **26sp** (1sp letter spacing), gear icon 30dp → 24dp in a 40dp button, row gap 20dp → 12dp.
- Result: the card is now **~116dp tall** (was ~200dp) and the title column is **~184dp** wide, so "JDH Fashion" (~169dp) and the subtitle both fit on **one line**. Both texts also carry `maxLines = 1` + ellipsis as a safety net for narrower screens.
- Same wrapping guard applied everywhere else a long title could break: `SectionCard` titles (product/order names) are now one line with ellipsis, and the Settings screen subtitle is one line with ellipsis.
- **Graphics polish (built-ins only, black/silver theme kept):** one consistent 20dp corner radius across header, section cards, stat cards and gradient buttons (was 28/26/24dp mixed), tighter 14–16dp card paddings, training entry boxes 16dp. No functionality, labels or navigation changed; all scroll-hang fixes kept.
- Unchanged: reply path, Settings screen, AI Training, listener rebind logic, all DataStore keys. Saved settings survive the update.

## v1.4.0 — separate Settings screen + AI Training (Q&A) + premium graphics

**Settings moved to their own screen.** All settings used to live on the Home tab, making it very long. Now Home is a dashboard only — JDH logo header, today's stats (plus a line showing how many Q&A pairs the bot has been trained with), Listener Status card, Live Log and Test reply. Everything else moved to a dedicated **Settings screen**, opened from the **gear icon** in the top header (bottom nav keeps its 5 tabs: Home / Products / Orders / History / Shop): Permissions, Automation Controls and AI Configuration. The draft / Save behaviour is unchanged — toggles and fields edit a local draft and nothing is saved until "Save Settings" is pressed — and it is the same `SettingsRepository.update` with the same DataStore keys, so the service reads exactly what it read before and saved settings survive the update.

**AI Training (প্রশ্ন ও উত্তর).** A new section inside Settings where the owner teaches the bot exact question → answer pairs — add, edit, delete, or reset to the built-in defaults. Stored in a new `replypilot_training` DataStore (existing DataStore keys untouched). Two uses:
- **Direct match (no AI call):** in `MultiAppReplyListenerService`, after handover and closed-hours checks and before the AI call, the incoming message is matched against trained questions (normalised: lowercase, trimmed, collapsed spaces, trailing punctuation dropped; exact match wins, otherwise the longest trained question of ≥ 3 characters that appears inside the message wins). On a match the trained answer is sent directly via RemoteInput, logged as "Sent (trained answer)" and saved in History as SENT — instant, no API call, always the exact words. Reply order is now handover → closed hours → trained answer → AI.
- **Prompt injection:** the trained pairs are also appended to the AI system prompt (via `buildEffectivePrompt(..., trained)`), so paraphrased versions of a trained question are answered from them too.
- **Test reply** checks the trained answer first as well, so the owner can verify training without sending a real message (it shows "শেখানো উত্তর: …").
- Seeded with 2 defaults only while the store is empty: ("দোকান কোথায়" → "দোকানের ঠিকানা মালিক শীঘ্রই জানাবেন।") and ("ডেলিভারি চার্জ কত" → "ঢাকায় ডেলিভারি ৳৬০, ঢাকার বাইরে ৳১২০।"). "লাল শার্ট কত" is deliberately not seeded — product data already answers it.
- Example to try: add "তোমাদের দোকান কখন খোলে?" → "সকাল ১০টা থেকে রাত ১০টা পর্যন্ত খোলা।", then Test reply with that question, then send it as a real TikTok message — the trained answer must be sent.

**Premium graphics (built-ins only, black/silver JDH theme kept):** section cards now have a diagonal silver gradient, a thin silver border and a short silver underline under the title; primary actions use a new silver-gradient pill `GradientButton` with a springy press (Save Settings, Test reply, add training); the header has a slow silver shine sweeping across it; stat cards have a thin accent strip across the top; the Settings screen fades/slides in over the tabs. All scroll-hang fixes are kept (lazy lists with keys, capped log, IO flows).

**Other good additions:** a "ডিফল্টে ফিরিয়ে নিন" (reset to defaults) button in the Training section; the trained-answer count is shown on Home under the stats with a "শেখান" shortcut that opens Settings.

Unchanged: reply path order (handover → closed hours → trained answer → AI), dedupe 30s, 4s cooldown, group controls, ignored contacts, reply delay, `AiReplyClient`, API key/model/base URL handling, existing DataStore keys, listener rebind logic. Saved API key / model / base URL / prompt survive the update.

## v1.3.2 — revive the dead listener (forced rebind)

**Diagnosis, proved from the phone screenshots (2026-12-06 17:27–17:28 Dhaka, v1.3.1 installed).** Master automation ON, TikTok ON, Listener Status said "Connected · 06 Dec, 15:27", last notification "06 Dec, 15:32 · com.miui.gallery · মোট 6টি" — but a real TikTok message from samiya2282 ("লাল শার্ট আছে") arrived at 17:27 with Reply/Open chat, and the live log stayed at 0 events, stats all 0, History empty. `onNotificationPosted()` records EVERY notification before any filtering and `processNotification()` logs/skips everything, so if it had run, lastSeen would have been 17:27 / `com.zhiliaoapp.musically` / count 7. It was still 15:32 / gallery / 6: the service process died after 15:32 (MIUI killed the background process) and the system never rebound it. The "Connected 15:27" label was **stale** — `onListenerDisconnected()` never ran because the process was killed without a callback. The live log was empty because `ActivityFeed` is in-memory only and the app process restarted when he opened it. This is a system/MIUI binding problem, NOT a reply-logic problem: Test reply works, AI config is fine, Master is ON, TikTok is ON. Why it worked before: v1.0.0 at 12:43–12:54 was freshly installed with a live listener binding; after updates + time passing, MIUI kills the background service and does not rebind it, even though Settings still shows Enabled.

**Fixes:**
- **Forced rebind on app open:** `MainActivity.onResume()` (which also runs on launch) calls `NotificationListenerService.requestRebind(ComponentName(this, MultiAppReplyListenerService::class.java))` whenever notification access is enabled — the documented recovery for a dead listener binding (API 24+, minSdk 26, guarded with a try/catch that logs to the feed instead of crashing). Harmless when already bound.
- **Reconnect button:** the Home Listener Status card has "লিসেনার আবার চালু করুন (Reconnect)" — same `requestRebind()` on demand, with a Bengali result line ("Reconnect করা হয়েছে — ১০ সেকেন্ড পর Status দেখো" or "Notification access চালু নেই — Open settings থেকে চালু করুন") and the attempt logged to the live feed.
- **Staleness warning:** if the listener claims Connected but the last-seen notification is older than ~15 minutes, the card shows an amber warning (phrased as a warning, not a fact): the phone may have killed the service — tap Reconnect, then send a message and check whether "শেষ নোটিফিকেশন" updates.
- **Persisted live log:** every `ActivityFeed` line is now also saved (last 30, newest first) to the `replypilot_listener` DataStore via a persister hook set by the service in `onCreate()` (cleared in `onDestroy()`), and Home + History merge the persisted log with the in-memory feed — so "0 events" after a restart no longer hides earlier activity. Cheap: cap 30, single-Text rows, stable keys; scroll-hang fixes kept.
- **Autostart guidance:** the card now also says to turn Autostart ON (Settings → Apps → ReplyPilot → Autostart) and lock the app in Recents, or the phone will keep killing the background service. Battery-optimisation button kept. No foreground service in this version — rebind + reconnect + battery/autostart guidance is the targeted fix.
- Unchanged: reply path, dedupe, cooldown, handover, closed hours, effective prompt, `AiReplyClient`, all DataStore keys. Saved API key / model / base URL / prompt survive the update.

**If auto-reply still fails after installing v1.3.2:** (1) open the app — rebind happens automatically — or tap Reconnect on the Listener Status card; (2) press "ব্যাটারি সেভিং বন্ধ করুন", turn Autostart ON in phone Settings, lock the app in Recents, restart the phone; (3) Master ON + Save Settings; (4) send ONE new TikTok message — "শেষ নোটিফিকেশন" must update to that time/package, the live log must show activity, and History must show SENT (or SKIPPED with a reason). If "শেষ নোটিফিকেশন" still does not move, repeat the toggle-OFF/ON of Notification access.

## v1.3.1 — diagnostics + resilience (listener binding)

**New diagnosis, proved from code + phone evidence.** v1.3.0 fixed grouped messages, but a real TikTok message still got no reply and History stayed completely empty — not even a SKIPPED entry, even though v1.3.0 saves one for every dropped notification. Test reply still worked, so the AI config is fine. An empty History after a real message means `processNotification()` either never ran (the listener binding is dead) or threw before any skip/log:
- **The live log was invisible.** `ActivityFeed` had a single `listener` slot and only the History tab ever subscribed to it — Home never did. So "Service error", "History save failed" and skip lines could not be seen while the owner was on Home staring at all-zero stats. The log is also in-memory only, so it is empty after a restart.
- **The Android switch lies on MIUI.** Notification access can still show "Enabled" while the binding died after an app update (very common on Xiaomi) — the service then receives nothing at all.
- **A corrupt settings store could kill the service silently.** `settingsRepository.settings.first()` throws on a corrupt DataStore file; the error only went to the invisible `ActivityFeed`.

**Fixes:**
- **Visible diagnostics:** the live log is now shown on Home too (capped at 30 lines, cheap single-Text rows with stable keys — scroll-hang fixes kept). `ActivityFeed` now supports several listeners, so Home and History both subscribe.
- **Listener status card on Home:** shows whether the service is really connected (`onListenerConnected()` / `onListenerDisconnected()` persisted to a small `replypilot_listener` DataStore), when it connected/disconnected, the last notification the service saw (time + package + total count, recorded for EVERY posted notification before any filtering), plus "Open settings", "Refresh status" and a "ব্যাটারি সেভিং বন্ধ করুন" button (battery-optimisation exemption, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`) with a Bengali note: on Xiaomi, toggle notification access OFF then ON after an update and keep Autostart on. If a message arrives but "last notification seen" never changes, the binding is dead.
- **Resilience:** `SettingsRepository.settings` now `.catch { emit(AppSettings()) }`, and `processNotification()` falls back to defaults with a visible log line instead of dying. History-save failures still surface in the now-visible live log.
- Unchanged: no foreground service, and the reply path, dedupe, cooldown, handover, closed hours, effective prompt, `AiReplyClient` and all DataStore keys are untouched. Saved API key / model / base URL / prompt survive the update.

**Premium graphics (v1.3.1, built-ins only):** the header card now has a diagonal silver gradient, a larger 96dp logo with a soft silver glow shadow, a faint static outer ring plus the pulsing ring, generous spacing and a letter-spaced title; stat cards have a diagonal gradient, a thin silver border and the shimmer sweep with springy press; bottom-nav tabs now slide gently as well as cross-fading; status pills already animate their colour. Black/silver JDH theme and all scroll-hang fixes (lazy lists with keys, capped log, IO flows) are kept.

**If auto-reply still fails after installing v1.3.1:** (1) toggle Notification access OFF then ON, restart the phone; (2) check the Listener status card — it must say Connected, and "last notification seen" must update when a message arrives; (3) Master ON + Save Settings; (4) send ONE new TikTok message and read History + the live log — it must show SENT, or SKIPPED with a reason.

## v1.3.0 — auto-reply fix (grouped messages) + advanced graphics

**Root causes, proved from code.** v1.2.0 worked in Test reply but real TikTok messages got no reply and left zero trace:
- The service returned **silently** (no log, no History) whenever Master was off, the platform was off, the notification was a group summary, it had no inline-reply action, or the title/text was blank. The first log line only appeared at "generating reply".
- Grouped / MessagingStyle notifications (e.g. 6 identical TikTok messages shown as 3 rows + "+3") often have a **blank `EXTRA_TEXT`** — the real text lives in `EXTRA_MESSAGES`, `EXTRA_TEXT_LINES`, `EXTRA_BIG_TEXT` or `EXTRA_SUMMARY_TEXT`. v1.2.0 only read `EXTRA_TEXT`, so grouped messages were dropped.
- Handover keywords were matched as **substrings**, so the short keyword "কল" falsely matched inside "সকাল", "বিকাল" etc. and those messages got no reply.

**Fixes:**
- **No silent returns:** every skipped notification is logged to the live feed AND saved in History with status **SKIPPED** and the reason (Master off, platform off, group summary with no reply action, empty text, group mode blocked, ignored contact, duplicate within 30s, 4s cooldown). The only silent return left is for packages that are not supported at all.
- **Grouped messages:** the service now extracts the message from `EXTRA_TEXT`, then `EXTRA_MESSAGES` (last message, sender included), then `EXTRA_TEXT_LINES`, `EXTRA_BIG_TEXT`, `EXTRA_SUMMARY_TEXT`. A group summary is processed if it carries an inline-reply action; otherwise it is logged as "group summary, no reply action".
- **Handover word match:** single-word keywords match whole words only (text split on non-letters/digits), multi-word phrases ("ফোনে কথা") still match as substrings. "সকাল" no longer triggers "কল".
- Dedupe (30s), 4s cooldown, group mention-only, ignored contacts, reply delay, closed hours and the effective prompt are unchanged. API key / model / base URL handling and all DataStore keys are untouched.

**Advanced graphics (built-ins only):** the JDH logo on Home now wears a silver ring that slowly pulses outwards and fades; stat cards have a slow silver shimmer sweep and a springy press (scale 0.96 on press); bottom-nav tabs cross-fade; status pills animate their colour when the status changes. Black/silver JDH theme and all scroll-hang fixes are kept.

## v1.2.0 — logo design

- **Real JDH Fashion logo** — the silver "JDH FASHION" wordmark in a white circle on black, cropped from Abdullah's TikTok share-profile screenshot (580×580, downscaled to 384×384), is now the app's identity: embedded as Base64 in `data/LogoData.kt` and shown in a circular frame with a thin silver ring at the top of Home. It is embedded as text, not a binary drawable, because the GitHub snapshot push carries UTF-8 files only. For the same reason the launcher icon could not be changed through this push route — the app keeps its default launcher icon; Abdullah can set the logo as the icon later from Android Studio if he wants.
- **Black / silver theme** — pure black background (#000000), silver/white text, silver gradient accents, 24dp rounded cards, silver-ringed logo header. Crimson is kept only for errors and important buttons. All v1.1.0 features (Products, Orders, History, Shop, handover, closed hours, Test reply, scroll fixes) are unchanged; the auto-reply path and all DataStore keys are untouched, so saved API key / base URL / model / prompt survive the update.

## v1.1.0 features

- **Design** — premium JDH Fashion look: gradient header card, rounded 20dp cards, 2-column stat grid, bottom navigation (Home / Products / Orders / History / Shop), status pills (green Sent, amber Handover, red Error, blue Closed), stock badges (red out of stock, amber low stock ≤ 3, green in stock), order status colours.
- **Home tab** — today's stats in a 2-column grid (messages, replies sent, errors, new orders), the AI Training count with a shortcut to Settings, Listener Status card (v1.3.1+), the live log, and a **Test reply** preview: type a customer message and see what the bot would say using the generated shop prompt — test only, nothing is sent. Permissions, automation controls and AI configuration moved to the separate **Settings screen** (gear icon in the header) in v1.4.0.
- **Products tab (পণ্য)** — add/edit/delete products, stock +/− buttons, price edit, search. The AI's system prompt is **auto-generated from these products and the shop info**: in-stock products are listed with price and stock; out-of-stock products are listed separately as out of stock and the bot is told not to offer them unless the customer asks by name. This fixes the v1.0 bug where the bot offered the out-of-stock white panjabi. Seeded on first run with: Red shirt (M) ৳850 stock 12, White panjabi (L) ৳1450 stock 0, Leather sandal ৳1200 stock 3. Your saved System prompt is kept as "Additional instructions" on top of the generated shop prompt (unless it is still the generic default).
- **Orders tab (অর্ডার)** — order list, add manually, or create from a History entry (customer + platform prefilled). Total is auto-calculated: price × qty + delivery (Dhaka/outside toggle). Changing an order to CONFIRMED decrements that product's stock automatically. Statuses: NEW / CONFIRMED / DELIVERED / CANCELLED.
- **History tab (ইনবক্স / ইতিহাস)** — the live activity log (capped at 30 visible lines with "show more", lazy rows with stable keys) and the persisted history: every incoming message, sent reply, AI error, handover and closed-hours reply is saved (up to 100 entries, survives app restarts). Search + filter by platform, tap an entry for the full text, or create an order from it. The log lives only on this tab so Home never re-renders while scrolling.
- **Scroll performance** — all DataStore/JSON parsing runs on Dispatchers.IO via Flow (`flowOn`), settings/shop drafts initialise only until the user starts editing (no reset on every emission), the live log renders at most 30 cheap single-Text rows with stable keys, and log state updates are posted on the main thread in an isolated composable.
- **Shop tab (দোকানের তথ্য)** — edit address, delivery charges (Dhaka ৳60 / outside ৳120), payment (bKash or COD), return days (3), open/close hours (10:00–22:00), the closed-hours reply message, and the handover keywords.
- **Human handover** — if a message contains a handover word (default: মানুষ, মালিক, কল, ফোনে কথা, human, owner), the AI is not called; the event is logged as "Handover — owner needs to reply" and saved in History.
- **Closed hours** — outside opening hours the bot sends the fixed closed message (no AI call) and logs it.

## Important behavior and limitations

- The app only responds to notifications posted by the supported package names that expose a notification action containing `RemoteInput`. It cannot reply where an app does not publish an inline-reply action.
- Group detection uses Android's group-conversation extra and a title `Group: Sender` fallback. Notification formats vary by app and version; validate on each target app/device before relying on it.
- The group-chat controls are applied to WhatsApp and WhatsApp Business group notifications. Other platforms use their available notification metadata and do not have a platform-specific group toggle in this first release.
- A six-message in-memory conversation context is maintained per thread. It is cleared when the Android service process is killed.
- Activity logs are in-memory and are cleared when the process is recreated. The clear button clears the visible dashboard list only. History (Inbox) is persisted separately and survives restarts.
- The API key is stored in DataStore Preferences as requested. Preferences are app-private but are not encrypted by this implementation. Do not use a shared or compromised device; a production release should encrypt secrets with Android Keystore-backed encryption.
- Auto-replies are sent automatically. The configured system prompt should instruct the model not to make commitments, disclose sensitive data, or handle financial, legal, medical or other high-impact decisions without the account owner's review.
- Android may restrict background execution or notification actions. This implementation uses a `NotificationListenerService`, coroutine scope, bounded reply delay, deduplication and per-thread cooldown, but cannot guarantee delivery.
- Orders are created manually or from History only — the bot does not auto-parse orders from chat text.

## Package details

- Application ID: `com.replypilot.ai`
- Min SDK: 26 (Android 8.0)
- Target / compile SDK: 35
- Java / Kotlin target: 17
