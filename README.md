<img src="docs/images/icon.svg" width="72" alt="">

# Ginko

Android home screen widgets built with HTML, CSS and JavaScript. Use the four included widgets (clock and apps, weather, upcoming events, smart home) or write your own in the built-in editor, with tap actions and optional Home Assistant support.

Download the APK from the [latest release](https://github.com/hazymorning/Ginko/releases/latest); later versions install from Settings in the app. Requires Android 12 or newer. The app and its widgets are in English and German.

- [Template format](docs/WIDGET-FORMAT.md): what a template can use, tap actions, permissions and limits
- [Privacy](docs/PRIVACY.md): what the app sends where and what stays on your device

Templates run JavaScript and can open other apps and send them intents, so only import templates you trust.

Build it yourself with `./gradlew assembleDebug` (JDK 21 and the Android SDK). Licensed under [GPL-3.0](LICENSE).
