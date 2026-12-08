<img src="docs/images/icon.svg" width="72" alt="">

# Ginko

Ginko lets you turn HTML, CSS, and JavaScript into live widgets on your home screen. It's completely free, open source, and mostly exists as a replacement for KWGT (since it got bought out) and Tasker (since it makes my thumb hurt).

You can build pretty much anything with it, from a custom clock to a Home Assistant panel for your rooms, lights, and actions. A few examples are already included so you don't have to start from scratch.

**[Download for Android](https://github.com/hazymorning/Ginko/releases/latest)**

<br>

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/example-dark.webp">
  <img width="800" alt="The top of a home screen with two widgets: a greeting with the date, notes and calendar, and the weather for the coming hours" src="docs/images/example-light.webp">
</picture>

<br>

> [!TIP]
> Creating custom widgets is kind of a perfect job for AI, if that's your thing: give it the [template format](docs/WIDGET-FORMAT.md) and a description of what you want, then paste the result into the editor.

<br>

<details>
<summary><b>Features</b></summary>

<br>

- Editor with a live preview at every widget size
- Tap something in the preview to choose what it does on your home screen, like opening an app, a link, or a phone number, or running a Home Assistant action
- Weather for a place you pick, your next events, battery, and alarm
- Colors from your wallpaper and dark mode
- Home Assistant: finds your server on your network, signs in with your account, and shows live states
- Import templates from a file or a link, and share your own
- Sample data in the template list until weather, calendar, or Home Assistant are set up
- English and German

</details>
<details>
<summary><b>Example</b></summary>

<br>

A clock that opens your alarms when you tap it:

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

`widget` has the time, the widget's size, the language, battery, and next alarm, plus the weather and your events once you allow them. `data-action` makes an element tappable. Everything else is in the [template format](docs/WIDGET-FORMAT.md).

</details>
<details>
<summary><b>Requirements</b></summary>

<br>

Android 12 or newer. Home Assistant is optional and needs an admin account.

</details>
<details>
<summary><b>Installation</b></summary>

<br>

Download the APK from the [latest release](https://github.com/hazymorning/Ginko/releases/latest) and install it. After that, you can update right from the app's settings.

</details>
<details>
<summary><b>Privacy</b></summary>

<br>

Ginko connects to Open-Meteo for the weather and place search, to your Home Assistant, to GitHub to check for updates, and to the hosts you allow a template to use. Templates only get your location, calendar, or Home Assistant data after you allow it. There are no ads and nothing is tracked. More in [PRIVACY.md](docs/PRIVACY.md).

</details>
<details>
<summary><b>Security</b></summary>

<br>

Templates run JavaScript and can open other apps, so only import ones you trust. Home Assistant actions ask before they run until you allow them, and locks, alarms, and garage doors always ask. Your Home Assistant login is stored encrypted on your phone, and only official Ginko updates can be installed.

</details>
<details>
<summary><b>License</b></summary>

<br>

Ginko is free and open source under GPL-3.0.

</details>

<br><sub>If you like this app, a star is always appreciated. I don't really have any other way of knowing if anyone uses it, and it's a nice bit of motivation.</sub>
