# Game Boost

A tiny Android app for gaming. No root, no extra apps, about 60 KB.

- **BOOST:** one tap blocks every app's internet except the ones you allow, and closes background apps.
- **Tap a game, then Boost:** does the same, then opens the game, and turns itself off when you leave it.
- **No lag added:** allowed apps skip the blocker completely.
- **Clear cache:** clears other apps' cache, for all apps, all except the ones you tick, or only those.
- **Light:** does nothing at all when boost is off, and no work to block traffic while it's on.

## Install

1. Download `game-boost.apk` from the [latest release](../../releases/tag/latest) and open it on your phone.
2. Open Game Boost, tap your game and then Boost (or tap BOOST), and allow the VPN request once.

## Turn on auto-close (once)

Tap the grey box in the app, then:

1. **Accessibility** → Game Boost auto-close → on.
2. If that switch is greyed out: **App info** → ⋮ → **Allow restricted settings**, then step 1 again.

## If your phone keeps turning auto-close off

Phone cleaners and "Clear all" can force-stop Game Boost, and Android then switches its accessibility helper off. No app can prevent that without root, but Game Boost can switch it back on by itself. Allow it once, from a computer with [adb](https://developer.android.com/tools/adb) and USB debugging on:

```
adb shell pm grant io.github.josephgyimah.gameboost android.permission.WRITE_SECURE_SETTINGS
```

It then comes back whenever you open the app or press Boost. Your other accessibility services aren't touched. This lasts until you uninstall the app; to undo it, run the same command with `revoke` instead of `grant`.

## Clear cache

Clears other apps' temporary files. Logins, saves and settings stay: Game Boost never taps **Clear storage** or **Clear data**.

- **All apps:** Android's own "clear all app cache" screen does every app at once, hidden ones too, after you allow **All files access** once. Or pick **Tap each app**.
- **All except ticked / Only ticked:** tick **Skip** or **Clear** in the list. Auto-close then taps **Clear cache** in each app, tries again where it didn't work, and names the apps it couldn't clear under the button.

## The list

Apps you changed are shown first, then the ones ticked by default. The button beside the search switches between **All** and **Modified** (only the apps you changed). Tap **?** in the search box for a reminder of these.

- **Net:** keeps internet while boosting.
- **Keep:** never closed (tick chat apps so you still get messages).
- **Close:** preinstalled apps that may be closed. Everything else that came with the phone is left alone.
- **Skip / Clear:** shown when the cache cleaner isn't set to all apps.

## Limits

- Closed apps get no notifications until you open them again.
- A few low-level system services can still reach the internet; no app can block those without root.
- Only one VPN can run at a time.
- Android doesn't let an app clear other apps' cache directly, so it's done by Android's screen or by tapping. Tapping each app skips hidden system apps, and apps make new cache once you use them.

## Your own signing key

`app/gameboost-key.p12` is a shared key so updates install over the old app. To use your own, add the GitHub secrets `SIGNING_KEY_B64` (your .p12 in base64), `SIGNING_PASSWORD` and `SIGNING_ALIAS`. Switching keys means uninstalling the old app once.

## Build and tests

Every push to `main` builds the APK onto the `latest` release and runs unit tests, lint and 22 tests on Android 15 and 16 emulators, including tapping through the real screen. A second emulator measures speed and memory (`ci/bench.sh`).
