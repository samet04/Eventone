<p align="center">
  <img src="docs/images/hero.png" alt="Eventone, a system-wide equalizer for Android, in light and dark theme">
</p>

<p align="center">
  <a href="https://github.com/samet04/Eventone/releases/latest"><img src="https://img.shields.io/github/v/release/samet04/Eventone?label=Release&color=3B4A78" alt="Latest release"></a>
  <a href="https://github.com/samet04/Eventone/releases"><img src="https://img.shields.io/github/downloads/samet04/Eventone/total?label=Downloads&color=3B4A78" alt="Downloads"></a>
  <img src="https://img.shields.io/badge/Android-9%2B-3DDC84?logo=android&logoColor=white" alt="Android 9 or later">
  <img src="https://img.shields.io/badge/Root-not%20required-2EA043" alt="No root required">
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin and Jetpack Compose">
  <img src="https://img.shields.io/badge/Languages-9-1F6FEB" alt="9 languages">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-CC%20BY--NC--SA%204.0-lightgrey" alt="License CC BY-NC-SA 4.0"></a>
</p>

# Eventone

Eventone is a system-wide equalizer and sound processor for Android. It works with every app that plays
audio – music players, video apps, browsers, games – without root and without the apps having to
support it.

## Screenshots

<p align="center">
  <img src="docs/images/sound.png" width="32%" alt="Graphic equalizer">
  <img src="docs/images/dynamics.png" width="32%" alt="Dynamics">
  <img src="docs/images/space.png" width="32%" alt="Reverb and surround">
  <img src="docs/images/personal.png" width="32%" alt="Device and app profiles">
  <img src="docs/images/autoeq.png" width="32%" alt="AutoEQ headphone search">
  <img src="docs/images/settings.png" width="32%" alt="Settings">
</p>

## Features

**Sound**
- 10-band graphic equalizer (processed internally with 31 third-octave bands), optionally with
  separate curves for the left and right channel
- Automatic pre-amp that prevents clipping from boosts
- Equal loudness: keeps bass and treble audible at low volume (ISO 226)
- Bass and treble booster with adjustable corner frequency
- Smooth live spectrum, shown with the equalizer applied, and response graph

**Dynamics**
- Compressor / night mode for films with quiet dialogue
- Volume leveler that evens out loudness differences between songs and videos
- Dynamic bass, noise gate, limiter, attenuator and channel balance

**Space**
- Reverb with four room types, applied to all apps
- Surround virtualizer for headphones

**Personal**
- Headphone correction: search the [AutoEQ](https://github.com/jaakkopasanen/AutoEq) database
  of about 8,800 headphones in the app, or load a `ParametricEQ.txt` / `GraphicEQ.txt` file
- Hearing profile from a short hearing test
- Device profiles: every output device (speaker, wired, Bluetooth, USB) keeps its own settings
- App profiles: apps that announce their playback, as many music players do, get their own settings
- Backup and restore of all settings and profiles as a JSON file

**Everywhere**
- Quick settings tile, home screen widget, A/B comparison and undo
- Opens from the "Equalizer" entry of music players
- Update check: reports new releases on GitHub, with the option to skip a version
- Material You colors, light and dark theme, themed icon
- Optional Liquid Glass look; its refraction needs Android 13 or later
- English, German, Spanish, French, Italian, Dutch, Polish, Portuguese and Turkish

## How it works

The equalizer, dynamics and limiter run in a `DynamicsProcessing` effect attached to the global
output mix (audio session 0), which Android applies to all playback.

Reverb is not offered as a global effect by the public API; normally it only reaches apps that
announce their audio session. To make it work with every app, the reverb is created as an insert
effect on the output mix through the hidden `AudioEffect` constructor. This uses reflection on an
API that is not on Android's blocked list, but it is not public API and may stop working on future
Android versions or on some devices. The app then falls back to the reverb for apps that announce
their session, and shows this in the interface.

Device manufacturers can change or remove audio effects. If a device does not support the
multiband stage, the app shows which features have no effect.

## Permissions and privacy

The app contains no analytics, ads or tracking. It only connects to GitHub, for the two purposes
listed under `INTERNET`; as with any website, GitHub sees the IP address.

If backup is turned on in the Android settings, Android may also save the app's settings and profiles,
including the hearing profile, to the user's Google account.

| Permission | Why |
| --- | --- |
| `MODIFY_AUDIO_SETTINGS` | Attach the audio effects |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS` | Keep the effects running while other apps play; the notification turns them off |
| `RECEIVE_BOOT_COMPLETED` | Restore the effects after a restart if they were on |
| `RECORD_AUDIO` | Only for the optional spectrum analyzer, requested when it is turned on. Android requires it to analyze the output; nothing is recorded or stored |
| `INTERNET` | AutoEQ search: downloads the headphone list and the chosen correction from `raw.githubusercontent.com`. Update check: asks `api.github.com` for the latest release, at most once a day when the app is opened; can be turned off in the settings |

App profiles deliberately do without notification access. It would reveal the playing app more
reliably, but Google Play Protect blocks apps from outside the Play Store that declare it.

## License

© 2026 Samet Azak

This project is licensed under the
[Creative Commons Attribution-NonCommercial-ShareAlike 4.0 International](https://creativecommons.org/licenses/by-nc-sa/4.0/)
license (CC BY-NC-SA 4.0); see [LICENSE](LICENSE). You may share and adapt it for non-commercial
purposes if you give credit and distribute your changes under the same license.

The libraries used by the app (AndroidX, Jetpack Compose, Kotlin) are licensed under the
Apache License 2.0 and keep their own license.

## Credits

Headphone corrections come from the [AutoEQ](https://github.com/jaakkopasanen/AutoEq) project by
Jaakko Pasanen, released under the MIT license. They are downloaded on demand and not included
in this repository.

The Liquid Glass look is inspired by [liquid-glass-react](https://github.com/rdev/liquid-glass-react)
by Max Rovensky. It is an independent implementation and contains no code from that project.
