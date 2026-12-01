<img src="docs/images/icon.svg" width="72" alt="">

# Ginko

Almost any widget you can think of, on your Android home screen.

Each Ginko widget is a small web page: plain HTML, CSS and JavaScript. Whatever a web page can show, a widget can show, from a clock in exactly your style to a weather chart, your next appointments or a whole little Home Assistant dashboard with rooms, lights and scenes.

Widgets can use the weather, your calendar, battery and alarm, and live data from Home Assistant. They take on your wallpaper's colors, follow dark mode and react to taps: open an app or a link, or switch a light. Four widgets come with the app to start from: Clock & Apps, Weather, Next up and Smart Home. Change them in the built-in editor with its live preview, or write your own.

If you'd rather not write the code yourself, describe the widget to an AI assistant and paste what it writes into the editor. A template is plain HTML, so this works well; give it the [template format](docs/WIDGET-FORMAT.md) so it knows what Ginko offers.

**[Download the latest release](https://github.com/hazymorning/Ginko/releases/latest)** for Android 12 or newer, in English and German. Later versions install from Settings in the app.

<details>
<summary>What a template looks like</summary>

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

`window.widget` holds the time, the widget's size, the language, battery and next alarm, and, once you allow it, the weather and your events. `data-action` makes an element tappable. Everything a template can use is in the [template format](docs/WIDGET-FORMAT.md).

</details>

<details>
<summary>Home Assistant</summary>

<br>

Ginko finds your Home Assistant on the local network and signs in with your account. A template can contain Home Assistant templates such as `{{ states('sensor.outdoor_temperature') }}`, which your server fills in, and with live updates on, the widget follows changes right away. Taps can run actions such as `ha:light.toggle`. Each action asks before it runs until you allow it; locks, alarms and garage doors ask every time.

</details>

<details>
<summary>Privacy and permissions</summary>

<br>

No account, no ads, no analytics. A template gets your location, calendar, Home Assistant or internet access only once you allow it, and you can take that back at any time. Templates run JavaScript and can open other apps, so only import templates you trust. What the app sends where is in [PRIVACY.md](docs/PRIVACY.md).

</details>
