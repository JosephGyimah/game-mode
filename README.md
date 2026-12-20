# Game Mode (Game Boost app)

A tiny Android app (no root) for gaming on the iQOO Z10 Turbo:

- **Blocks internet for every app except your game.** It uses a local VPN that never leaves the phone. Your game is left out of it, so its ping is untouched.
- **Closes background apps** before you play.
- **One tap to play:** ▶ next to a game turns blocking on, closes apps, then opens the game. It turns itself off when you leave the game (needs the accessibility helper).

## Install

1. Download `game-boost.apk` from the **latest** release of this repo on your phone.
2. Open it and allow "Install unknown apps" when asked.
3. Open Game Boost, tap ▶ next to your game, and allow the VPN request once.

## Closing apps: pick one way

Android 14 and newer don't let normal apps close other apps, so Game Boost uses one of these:

| Way | Speed | Setup |
|---|---|---|
| **Shizuku** (best) | About 1 second, real force stop | Install Shizuku, start it with Wireless debugging. Restart it after each phone reboot. |
| **Auto-tap** | About 1 second per app, you see Settings flash | Turn on "Game Boost auto-close" in Accessibility. |

**Shizuku setup:** install Shizuku (GitHub or Play Store) → Settings → About phone → tap Software version 7 times → Developer options → turn on Wireless debugging → in Shizuku tap **Pair**, enter the code → tap **Start** → in Game Boost tap the grey box and allow it.

**Auto-tap setup:** Settings → Accessibility → Game Boost auto-close → on. If it's greyed out, go to Settings → Apps → Game Boost → ⋮ → **Allow restricted settings** first. If vivo keeps switching it off, allow Game Boost to autostart and run in the background (i Manager / battery settings).

## The list

- **Net:** this app keeps internet while boosting (tick Discord, or Google Play services if your game logs in with Google).
- **Keep:** this app is never closed (good for WhatsApp, so you still get messages after playing).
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
- **11 tests on an Android 15 emulator:** blocks internet for other apps, keeps it for allowed apps, applies list changes live, restores internet when turned off, survives 20 quick on/off cycles with no leaked threads, Shizuku force stop, auto-tap force stop on Android 15's App info screen, picks the best way to close apps, turns off after leaving the game, and stays on during a notification pull-down.
- **Lint.**

Not covered by the emulator: vivo/iQOO's own Settings screens and battery manager, and real in-game ping. Debug builds log what auto-tap sees (tag `GameBoost`) to help tune it for other phones.

## Code map

| File | What it does |
|---|---|
| `BoostVpnService.java` | The blocking VPN. Sleeps until a blocked app sends something, then drops it. |
| `Closer.java` | Picks the way to close apps: Shizuku → auto-tap → basic. |
| `ShellService.java` | Runs under Shizuku with ADB rights; runs `cmd activity force-stop`. |
| `BoostAccessibility.java` | Auto-tap Force stop, and turning boost off after you leave the game. |
| `MainActivity.java` | The screen. |
| `BoostTile.java` | Quick Settings tile. |
