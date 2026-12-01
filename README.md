<img src="docs/images/icon.svg" width="72" alt="">

# Ginko

Ginko is an Android app for home screen widgets that you build like a tiny website. It's available in English and German.

**[Download for Android](https://github.com/hazymorning/Ginko/releases/latest)**

<br>

Every widget in Ginko is a small web page: HTML for the content, CSS for the look and JavaScript for anything that changes. If you have ever made a website, this will feel familiar. Ginko shows the page as a widget on your home screen and keeps it up to date.

That's why almost any widget is possible, from a clock in your own design to a small Home Assistant dashboard with your rooms, lights and scenes. Five widgets come with the app, ready to use or to change in the editor: Clock & Apps, Weather, Next up, Smart Home and Tiles.

You don't have to write the code yourself. Since a widget is just HTML, an AI assistant can write one from a short description. Give it the [template format](docs/WIDGET-FORMAT.md) together with what you want, then paste the result into the editor.

<br>

<details>
<summary><b>Features</b></summary>

<br>

- Editor with a live preview in every widget size
- Tap an element in the preview to choose what it does on the home screen: open an app, a link or a phone number, or run a Home Assistant action
- Weather for a place you choose, your next events, battery and alarm
- Colors from your wallpaper, and dark mode
- Home Assistant: finds your server on the local network, signs in with your account and shows live states
- Templates can be imported from a file or a link, and shared
- Until weather, calendar or Home Assistant are set up, the template list shows the widgets with sample data

</details>
<details>
<summary><b>Example</b></summary>

<br>

A clock that opens your alarms when tapped:

```html
<!doctype html>
<meta name="widget-refresh" content="60">
<style>
  html, body { margin: 0; height: 100%; }
  body { display: grid; place-items: center; font: 600 44px sans-serif; color: var(--sys-on-wallpaper); }
</style>
<div id="time" data-action="intent" data-intent-action="android.intent.action.SHOW_ALARMS"></div>
<script>
  document.getElementById('time').textContent =
    new Date(widget.now).toLocaleTimeString(widget.locale, { hour: '2-digit', minute: '2-digit' });
</script>
```

`widget` holds the time, the widget's size, the language, battery and next alarm, and once you allow it, the weather and your events. `data-action` makes an element tappable. Everything a widget can use is described in the [template format](docs/WIDGET-FORMAT.md).

</details>
<details>
<summary><b>Requirements</b></summary>

<br>

Android 12 or newer. Home Assistant is optional and needs an administrator account.

</details>
<details>
<summary><b>Installation</b></summary>

<br>

Download the APK from the [latest release](https://github.com/hazymorning/Ginko/releases/latest) and install it. Updates can be installed from the settings.

</details>
<details>
<summary><b>Privacy</b></summary>

<br>

Ginko connects to Open-Meteo for the weather and the place search, to your Home Assistant, to GitHub for the update check, and to the hosts you allow a template. A template only gets your location, calendar or Home Assistant data once you allow it. No analytics, no ads, no tracking. Details are in [PRIVACY.md](docs/PRIVACY.md).

</details>
<details>
<summary><b>Security</b></summary>

<br>

Templates run JavaScript and can open other apps, so only import templates you trust. Home Assistant actions ask before they run until you allow them; locks, alarms and garage doors ask every time. The Home Assistant login is kept encrypted on the phone, and only official Ginko updates can be installed.

</details>
<details>
<summary><b>License</b></summary>

<br>

Ginko is free and open source (GPL-3.0).

</details>
