# Game Mode (Game Boost app)

A tiny Android app (no root) for gaming on the iQOO Z10 Turbo:

- **Blocks internet for every app except your game.** It uses a local VPN that never leaves the phone. Your game is left out of it, so its ping is untouched.
- **Closes background apps** before you play.
- **BOOST button:** one tap blocks other apps' internet and closes background apps.
- **One tap to play:** ▶ next to a game does the same, then opens the game. It turns itself off when you leave the game.
- **Light:** the part that keeps running uses about 11 to 15 MB (measured on an Android 15 emulator). The screen runs separately and ends as soon as you leave it.
- **No root and no extra apps.** About 50 KB, no libraries, sends no data anywhere.

## Install

1. Download `game-boost.apk` from the **latest** release of this repo on your phone.
2. Open it and allow "Install unknown apps" when asked.
3. Open Game Boost, tap ▶ next to your game, and allow the VPN request once.

## Closing apps (no extra apps needed)

Android 14 and newer don't let normal apps close other apps, so Game Boost uses its own **auto-close** helper: it opens each app's App info page and taps **Force stop** for you, behind a "Closing apps 3 of 12" screen. It takes about a second per app, and only closes apps that are actually running.

**Turn it on once:** in Game Boost tap the grey "Tap here to turn on auto-close" box →

1. **Accessibility** → Game Boost auto-close → on.
2. If that switch is greyed out: **App info** → ⋮ (top right) → **Allow restricted settings**, then do step 1 again.

On iQOO, also let Game Boost run in the background (battery settings) so vivo doesn't switch the helper off.

## The list

Ticked apps are always at the top.

- **Net:** this app keeps internet while boosting (tick Discord, or Google Play services if your game logs in with Google).
- **Keep** (your apps): never closed (good for WhatsApp, so you still get messages after playing).
- **Close** (apps that came with the phone): auto-close may stop it. Everything that came with the phone is left alone except these, which are ticked for you: Camera, Global search, vivoshare, ImageAlgoService and GPT Agent. Untick any of them, or tick others under "Show system apps", at your own risk.
- **▶:** boost and play.

There's also a Quick Settings tile to switch blocking on and off.

## Good to know

- Closed apps don't get notifications until you open them again. Use **Keep** for chat apps.
- Phone system apps are never closed. A few low-level system services can still reach the internet; Android doesn't let any no-root app block those.
- Only one VPN can run at a time, so this replaces any other VPN while it's on.
- iQOO's own **Ultra Game Mode** also clears memory and blocks notifications. Both can run together.

## Build it yourself

Pushing to `main` builds the APK on GitHub Actions and puts it on the `latest` release.
Locally: open the folder in Android Studio and run `assembleRelease` (Gradle 8.14).

`app/gameboost-key.p12` is a shared personal-use signing key, so updates install over the old app. Because this repo can be public, anyone could sign an app with it. Before sharing the app widely, make your own key and add it as the GitHub secrets `SIGNING_KEY_B64` (the .p12 file in base64), `SIGNING_PASSWORD` and `SIGNING_ALIAS`. The build then uses your key instead. (Switching keys means uninstalling the old app once.)

## Tests

Every push runs:

- **Unit tests** for the rules that pick which apps to close (`CloseLogic`).
- **11 tests on an Android 15 emulator:** blocks internet for other apps, keeps it for allowed apps, applies list changes live, restores internet when turned off, survives 20 quick on/off cycles with no leaked threads, auto-close force-stops an app (with the cover screen), closes only running apps and finishes fast when there's nothing to close, never closes protected apps, turns off after leaving the game, and stays on during a notification pull-down.
- **Lint.**

Not covered by the emulator: vivo/iQOO's own Settings screens and battery manager, and real in-game ping. Debug builds log what auto-close sees (tag `GameBoost`) to help tune it for other phones.

## Code map

| File | What it does |
|---|---|
| `BoostVpnService.java` | The blocking VPN. Sleeps until a blocked app sends something, then drops it. |
| `Closer.java` | Picks which apps to close and hands them to auto-close. |
| `BoostAccessibility.java` | Auto-close (taps Force stop), the cover screen, and turning boost off after you leave the game. |
| `MainActivity.java` | The screen (runs in its own `:ui` process). |
| `BoostProvider.java` / `Remote.java` | How the screen talks to the background part. |
| `BoostTile.java` | Quick Settings tile. |
