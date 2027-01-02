# Template format

A template is an HTML file: a complete document or just a fragment, with CSS and optionally JavaScript. The app loads it into a WebView the size of the widget, captures the image and places an invisible tap area over every element with `data-action`.

## Rendering

- **1 CSS pixel = 1 dp.** The viewport is exactly the size of the widget, so a widget of 250 × 110 dp is a page of 250 × 110 px. `<meta name="viewport">` is ignored, and the system font size has no effect. For size decisions in JavaScript, read `widget.width` and `widget.height` (the size in dp, always set when scripts run); in pure CSS, use media queries or container queries.
- **The background is transparent.** Without a background of its own, the widget shows the home screen wallpaper; the built-in templates are made this way. For a card, give an element a `background` and a `border-radius`. Rounded corners on the `body` are kept: the app prevents the browser from extending the background of the `body` to the whole area.
- **Browser defaults apply.** The `body` has the usual 8 px margin; the built-in templates set `html, body { margin: 0; height: 100%; }`.
- **Sizes in the editor:** the preview opens at the size of the widget the editor was opened for, else of the smallest widget with this template, else of a new widget (2 × 2 cells). In "Design", you can pick other sizes in cells: those of Ginko's widgets on the home screen, one for each number of cells, and common ones. Once the widgets have shown the grid in landscape, the same sizes are there in landscape too.
- **Text that does not fit:** if text runs past the edge of the widget, or of an element that clips it, the editor warns and names the size and the sides. Text shortened on purpose does not count: an ellipsis (`text-overflow: ellipsis` on the element that holds the text), a line clamp (`display: -webkit-box; -webkit-box-orient: vertical; -webkit-line-clamp: 2; overflow: hidden`), lines that a clipping element hides whole while it shows others (a list that shows as many items as fit), text that fades out under a `mask-image`, and text placed far outside the widget or in a box too small to show anything, such as a label for screen readers.
- **System colors** are available as CSS variables, computed from the device's dynamic colors (Material You), with the same roles as in the app:
  `--sys-primary`, `--sys-on-primary`, `--sys-primary-container`, `--sys-on-primary-container`, the same four for `secondary` and `tertiary`, `--sys-error`, `--sys-on-error`, `--sys-surface`, `--sys-on-surface`, `--sys-surface-variant`, `--sys-on-surface-variant`, `--sys-surface-container-lowest`, `--sys-surface-container-low`, `--sys-surface-container`, `--sys-surface-container-high`, `--sys-surface-container-highest`, `--sys-outline`, `--sys-outline-variant`.
  When the wallpaper or the theme changes, the app renders the widgets again.
- **Text on the wallpaper:** `--sys-on-wallpaper` (text color), `--sys-on-wallpaper-variant` (secondary text color) and `--sys-wallpaper-shadow` (color for `text-shadow`) follow the wallpaper like the launcher's labels: dark text where the wallpaper calls for it, light text otherwise.
- **Launcher corner radii:** `--sys-widget-radius` (outer corners of the widget) and `--sys-widget-inner-radius` (elements inside it), in pixels. With `border-radius: var(--sys-widget-radius)` and `background: var(--sys-surface-container-high)` on the `body`, a widget looks like the system's widgets.
- **Light and dark:** `prefers-color-scheme` follows the system's dark mode. If a template uses `prefers-color-scheme`, `color-scheme`, a `--sys-*` variable or `widget.dark`, the app renders both variants, and the widget switches immediately when dark mode is toggled. Templates that are rendered every minute while live updates are on get only the current variant and are rendered again as soon as the mode changes; this halves the work done every minute.
- **App icons:** `<img src="/app-icon/com.whatsapp">` shows the icon of an installed app (PNG, 192 × 192 px), `/app-icon/@phone` that of the default phone app, likewise `@messages` (SMS), `@camera` and `@browser`. This works only for apps the template names literally: as an `app:` action or as an `/app-icon/` address. A script can build the address from such an action, as the clock does from `data-action="app:@phone"`. For any other app, `/app-icon/` answers 404, as for an app that is not installed, so a template cannot probe which apps are installed. With `?tint=RRGGBB` (exactly six hex digits, upper or lower case) the icon comes in one color like the system's themed icons, e.g. `<img src="/app-icon/@phone?tint=1b1c18">`: the monochrome layer of the adaptive icon in that color (on Android 12 and 12L, or if there is no monochrome layer, its foreground layer). Icons that are not adaptive stay unchanged; an invalid value returns status 400. A template reads the color from a `--sys-*` variable (values are `#rrggbb`): `getComputedStyle(document.documentElement).getPropertyValue('--sys-on-surface').trim().slice(1)`.
- **Font:** the app bundles Google Sans Flex (SIL Open Font License) and registers it on every page: `font-family: "Google Sans Flex", system-ui, sans-serif`. Its variable axes are available: weight 1 to 1000 (`font-weight`), width 25% to 151% (`font-stretch`), optical size 1 to 144 (`font-optical-sizing` or `"opsz"`) and roundness 0 to 100 (`font-variation-settings: "ROND" 100`). The font is only loaded when a template uses it.
- **Internet only with permission:** without a permission, a template loads nothing from the internet. If it tries (images, fonts, scripts, `fetch()`, WebSocket), the editor shows "Permission needed" with the host; after "Allow", that host works over `https:` and `wss:`. Unencrypted `http:` is never possible (mixed content). Navigation (links, forms, `location`) is blocked; taps work through `data-action`. Nothing a template stores in the browser (`sessionStorage`, IndexedDB, files) is there at the next render.
- **Not available:** resource hints (`<link rel="preconnect">`, `dns-prefetch`, `prerender`) and speculation rules, which would look up names past the permission check. The app makes them inert, also when a script inserts them: hint links become `<meta>` elements, speculation rules become plain text. Frames (`<iframe>`) become `<xmp>`, `<object>` and `<embed>` become `<x-object>` and `<x-embed>`, and `document.write` has no effect. There are no HTML streams (such as `streamHTML`), and `XMLHttpRequest` returns text, bytes or JSON but no documents; `DOMParser` turns text into one. `localStorage`, cookies, Cache Storage, storage buckets and workers are not available either. A template cannot create Trusted Types policies of its own; every HTML string a script inserts passes through the app's policy.

## Device data: `window.widget`

`window.widget` is available before any of the template's scripts run:

| Field | Contents |
|---|---|
| `widget.now` | Time of the render, ISO 8601 with UTC offset, e.g. `2026-11-26T08:15:00+01:00` |
| `widget.locale` | Language and region, e.g. `en-US` |
| `widget.hourCycle` | How the device shows times: `"h23"` with 24 hours, `"h12"` with AM and PM. This is a setting of its own, which `widget.locale` does not tell |
| `widget.battery` | `{ level, charging, source, minutesToFull, powerSave }`: `level` from 0 to 100; `charging` is `true` or `false`; `source` is what the phone is plugged into, `"ac"`, `"usb"`, `"wireless"`, `"dock"` or `null`; `minutesToFull` is Android's estimate while charging, or `null`; `powerSave` is `true` while battery saver is on |
| `widget.nextAlarm` | Next alarm (ISO 8601) or `null` |
| `widget.dark` | `true` while the dark variant is rendered |
| `widget.width`, `widget.height` | Widget size in dp |
| `widget.grid` | Where the widget sits in the home screen grid: `{ columns, rows, cellWidth, cellHeight, gapX, gapY }`, the cells it spans, the size of a one-cell widget and the space between two cells, in dp (see below) |
| `widget.location` | The weather location chosen in Settings, `{ name, latitude, longitude }`, or `null` (no location or no permission) |
| `widget.weather` | Weather for that location (see below) or `null` (no location, no permission, no data yet) |
| `widget.events` | Upcoming events (see below) or `null` (no permission or no calendar access) |
| `widget.bluetooth` | Connected Bluetooth devices (see below) or `null` (no permission) |
| `widget.storage` | `{ free, total }` in bytes, `free` in steps of 100 MB, or `null` if Android does not say |
| `widget.network` | `{ type, online }`: `type` is `"wifi"`, `"mobile"`, `"ethernet"`, `"other"` or `null` (no connection), `online` is `true` if Android reaches the internet over it |
| `widget.sound` | `{ mode, doNotDisturb }`: `mode` is `"normal"`, `"vibrate"` or `"silent"`, `doNotDisturb` is `true` or `false` |
| `widget.values` | What other apps such as Tasker have sent (see [below](#values-from-other-apps-widgetvalues)), each value as text under its name: `{ kitchen: "21.5" }`. Empty if there is nothing or without permission |
| `widget.homeAssistant` | `true` if Home Assistant rendered this document (also for the last render of an optional template, see [Home Assistant](#home-assistant-optional)), otherwise `false` |
| `widget.done()` | Reports "done" in asynchronous templates (see below) |

```html
<div id="time"></div>
<script>
  const format = { hour: '2-digit', minute: '2-digit', hourCycle: widget.hourCycle };
  document.getElementById('time').textContent = new Date(widget.now).toLocaleTimeString(widget.locale, format);
</script>
```

### Without JavaScript: `data-widget-value`

An element with `data-widget-value` shows a value, in the language and the formats of the device:

```html
<div data-widget-value="time">00:00</div>
<p>Battery: <b data-widget-value="battery"></b></p>
<p data-widget-value="event">No events</p>
```

| `data-widget-value` | Shows, for example |
|---|---|
| `time` | `14:05` |
| `date` | `Sun, December 27` |
| `battery` | `80%` |
| `battery.charging` | While the phone is charging: `Full in 35 min`, `Charging` as long as Android has no estimate, or `Fully charged` |
| `alarm` | The next alarm: `06:30`, on another day `Mon, 06:30` |
| `weather` | `4°, Partly cloudy`; `weather.temperature` and `weather.condition` show one of the two |
| `event` | The next event: `Dentist, 08:30`, on another day `Dentist, Mon, 08:30`; `event.title` and `event.time` show one of the two |
| `bluetooth` | The connected Bluetooth devices: `Headphones, 80% · Watch, 55%`; `bluetooth.name` and `bluetooth.battery` show the name and the battery level of the first one |
| `storage` | `42 GB free` |
| `network` | `Wi-Fi`, `Mobile data`, `Ethernet`, `Connected` (any other way) or `Offline` |
| `sound` | `Sound on`, `Vibrate`, `Silent` or `Do Not Disturb` |
| `values.<name>` | What another app has sent under this name, unchanged; `values.kitchen` for example (see [below](#values-from-other-apps-widgetvalues)) |

The value replaces everything the element has in it, before the template's scripts run. As long as there is none (no alarm set, no weather yet, nothing sent), the element keeps what the template has there. The next event is the next one to start, else one that has started, else one that lasts all day. The `weather` values need the same permission as `widget.weather`, the `event` values the same as `widget.events`, the `bluetooth` values the same as `widget.bluetooth`, the `values.…` ones the same as `widget.values`. The attribute must be in the source literally, not set by a script or by Jinja; the editor warns about values the app does not know.

### The home screen grid: `widget.grid`

Launchers tell a widget its size, not its cells. Ginko works the grid out from the sizes of all its widgets on the home screen: a widget n cells wide is n cells and n − 1 gaps wide, so two widgets of different widths give the width of a cell and of the gap. On Pixel Launcher with four columns, for example, a 2 × 2 widget gets `{ columns: 2, rows: 2, cellWidth: 66, cellHeight: 64, gapX: 29, gapY: 31 }`. A cell at column `i` (from 0) starts `i * (cellWidth + gapX)` dp from the left edge; something that size and in that place lines up with the icons and widgets around it.

As long as the widgets on the home screen are all of one size, or there are none, the cells are estimated: the widget's size is shared out like a typical grid for the screen (Pixel Launcher's, with four columns on phones and six from 600 dp), and the values change once another size is placed; widgets that use `widget.grid` are rendered again then. Some launchers size widgets freely: there, `columns * cellWidth + (columns - 1) * gapX` can differ from `widget.width` by a few dp.

### Weather: `widget.weather`

The app downloads the forecast from Open-Meteo (data under CC BY 4.0) at most every 30 minutes, shared by all widgets, and keeps it, so widgets show the last forecast while offline (up to 24 hours old). It is requested for the location's coordinates rounded to two decimal places, that is, for a point at most about 800 m away; `widget.location` keeps the coordinates of the chosen location. `hourly` always starts at the current hour and `daily` at today.

```js
{
  place: "Berlin", updated: "2026-11-28T18:45:00+01:00",      // time of the download
  units: { temperature: "°C", windSpeed: "km/h" },
  current: { temperature: 4.3, apparentTemperature: 0.9, humidity: 84, windSpeed: 14.4, precipitation: 0,
             isDay: false, code: 2, condition: "partly-cloudy", label: "Partly cloudy" },
  hourly: [ { time: "2026-11-28T19:00:00+01:00", temperature: 4.3, precipitationProbability: 5,
              isDay: false, code: 2, condition: "partly-cloudy", label: "Partly cloudy" } /* … 24 hours */ ],
  daily: [ { date: "2026-11-28", min: 1.2, max: 6.8, precipitationProbability: 20,
             sunrise: "2026-11-28T07:52:00+01:00", sunset: "2026-11-28T15:56:00+01:00",
             code: 3, condition: "overcast", label: "Overcast" } /* … 7 days */ ]
}
```

`code` is the WMO weather code; `condition` is one of `clear`, `mostly-clear`, `partly-cloudy`, `overcast`, `fog`, `drizzle`, `rain`, `heavy-rain`, `freezing-rain`, `snow`, `heavy-snow`, `showers`, `snow-showers`, `thunderstorm`; `label` is the name in the app's language ("Clear" instead of "Sunny" at night).

### Events: `widget.events`

The events of the visible calendars from now until 7 days from now that have not ended yet, without canceled events and declined invitations, sorted by start (all-day events first within each day), at most 30:

```js
[ { id: 4101, title: "Dentist", start: "2026-11-30T08:30:00+01:00", end: "2026-11-30T09:15:00+01:00",
    allDay: false, color: "#039be5", location: "Dr. Weber's office", calendar: "Personal" },
  { id: 4103, title: "First Sunday of Advent", start: "2026-11-29", end: "2026-11-30", allDay: true, /* … */ } ]
```

All-day events have dates instead of times (the end is exclusive). A tap on `url:content://com.android.calendar/events/<id>` opens the event, `url:content://com.android.calendar/time/<milliseconds>` the calendar at that time.

### Bluetooth devices: `widget.bluetooth`

The paired devices that are connected, those with a known battery level first:

```js
[ { name: "WH-1000XM5", type: "headphones", battery: 80 },
  { name: "Pixel Watch", type: "watch", battery: 55 },
  { name: "K380", type: "keyboard", battery: null } ]
```

`name` is the one in Android's Bluetooth settings. `type` is what the device says it is: `headphones`, `speaker`, `watch`, `keyboard`, `mouse`, `gamepad`, `car`, `phone`, `computer` or `null`. The list is empty while nothing is connected or Bluetooth is off.

`battery` is from 0 to 100, or `null` if the device does not tell Android its battery level; right after connecting, it can take some seconds. Earbuds are one device with one level: Android gives apps no levels for left, right and case. Android has no official way for apps to read battery levels of other devices, so a future version can end this; `battery` is `null` then.

A widget with the battery levels of the phone and everything connected to it:

```html
<p>Phone: <b data-widget-value="battery"></b></p>
<script>
  for (const { name, battery } of widget.bluetooth || []) {
    const row = document.createElement('p');
    row.textContent = battery === null ? name : `${name}: ${battery}%`;
    document.body.append(row);
  }
</script>
```

### Values from other apps: `widget.values`

Other apps can send text and numbers to Ginko: automation apps such as Tasker, the Home Assistant app, or one of your own. Ginko remembers them and updates the widgets that show them. To begin with, this is off: turn it on in Settings › "Values from other apps", or allow a template to show such values. That page then has everything to enter in Tasker, ready to copy, and lists what has arrived.

```html
<p>Kitchen: <b data-widget-value="values.kitchen">–</b> °C</p>
<div id="progress" style="height: 8px; border-radius: 4px; background: var(--sys-primary)"></div>
<script>
  document.getElementById('progress').style.width = `${Number(widget.values.progress ?? 0)}%`;
</script>
```

In the editor, "Insert" › "Value from another app" adds an element like the first one. In a script, every value is text, also a number; one that has not been sent is `undefined`. For a list or several fields in one value, send JSON and read it with `JSON.parse(widget.values.list ?? '[]')`. Line breaks arrive, too, and show with `white-space: pre-line`. Put values into the page with `textContent`, not `innerHTML`, as any app can send them.

**Names:** upper and lower case, spaces and punctuation make no difference. `Living Room`, `living-room` and `%LIVING_ROOM` are all the value `living_room`, both where an app sends it and where a template asks for it (`values.Living Room`, `widget.values['Living Room']`). Letters of any language are fine. A name has at most 100 characters.

**Limits:** Ginko keeps up to 100 values with up to 10,000 characters each and cuts off what is longer. When all 100 places are taken, those values still change, but new ones have to wait until you delete some in Settings.

#### Sending values

An app sends values as a broadcast with the action `io.github.hazymorning.ginko.SET_VALUES` to the package `io.github.hazymorning.ginko`. The package is required: without it, Android does not deliver the broadcast. Each extra is one value, with its key as the name. It can be text, a number, or true or false, and one broadcast can have several. Empty text deletes the value.

**Tasker:** the action "Send Intent" (under "Misc") with these entries. The other fields stay as they are.

| Field | Entry |
|---|---|
| Action | `io.github.hazymorning.ginko.SET_VALUES` |
| Extra | `kitchen:%temp` (name, colon and value, here that of the variable `%temp`) |
| Package | `io.github.hazymorning.ginko` |
| Target | `Broadcast Receiver` |

Tasker turns what looks like a number into one: `007` arrives as `7`, `1.50` as `1.5`, and long numbers can lose digits (decimals with more than seven digits, whole numbers above 2,147,483,647). With other text around it, such as `%temp °C`, a value arrives as it is. If a variable is not set, its name arrives (`%temp`).

**Home Assistant:** an action in an automation, with the name of your phone in the first line. The Home Assistant app on the phone carries it out:

```yaml
action: notify.mobile_app_your_phone
data:
  message: command_broadcast_intent
  data:
    intent_package_name: io.github.hazymorning.ginko
    intent_action: io.github.hazymorning.ginko.SET_VALUES
    intent_extras: "kitchen:{{ states('sensor.kitchen_temperature') | urlencode }}:String.urlencoded"
```

A comma separates several extras. This way, a widget shows states without Ginko being connected to Home Assistant.

**MacroDroid** ("Send Intent"), **Automate** ("Broadcast send") and similar apps have the same fields.

**An app of your own:**

```kotlin
context.sendBroadcast(
    Intent("io.github.hazymorning.ginko.SET_VALUES")
        .setPackage("io.github.hazymorning.ginko")
        .putExtra("kitchen", "21.5")
        .putExtra("progress", 40),
)
```

**From a computer,** to try it out:

```sh
adb shell am broadcast -a io.github.hazymorning.ginko.SET_VALUES -p io.github.hazymorning.ginko --es kitchen 21.5 --ei progress 40
```

If you have stopped Ginko with "Force stop" in Android's settings, it receives nothing until you open it again.

### When data changes

Templates that use `widget.location`, `widget.weather`, `widget.events`, `widget.bluetooth`, `widget.storage`, `widget.network`, `widget.sound` or a `data-widget-value` are updated regularly, like clocks, but only redrawn when their data has changed. A Bluetooth device that connects or disconnects updates the widgets that show devices right away; with live updates, so do plugging in the phone and changing the ringer mode. `widget.now`, `widget.battery` and `widget.nextAlarm` alone do not do that; a template that shows them needs [`widget-refresh`](#meta-tags).

Values from other apps need no regular updates: each one that arrives with a new text updates the widgets that show it. While the screen is on, this happens at once, up to twice a second. While it is off, it happens at most once a minute, and values sent within two seconds show together; if one is still waiting when the screen goes on, it shows within a minute or two. With battery saver on, Android can hold it back until the next value arrives, unless battery optimization is off for Ginko. A template that has just failed also waits a minute before the next try.

The app reads from the source which data a template uses, so these names must appear in it literally (`widget.weather`, not `const { weather } = widget`).

In the template list, a template gets made-up data while no location is chosen ("Your place" with a forecast), the calendar is not allowed (a few events this week) or Bluetooth is not allowed (headphones and a watch), and its card is marked "Sample". Widgets on the home screen never get it: they get `null` and show how to set things up.

## Actions: `data-action`

Elements with `data-action` become tappable. The tap area has exactly the size of the element (`getBoundingClientRect`). `aria-label` becomes the description for accessibility services, and the name of the tap area in the editor. A widget has at most 24 tap areas; the editor shows a warning for any further elements.

**Without code:** in "Design" in the editor, tap an area of the preview (or a row in the list "When tapped") and choose what it should do: open an app, a link, a phone number or an email address, Home Assistant (switch or display only, see [Home Assistant](#home-assistant-optional)), refresh the widget, or send an intent. The app writes the matching attributes into the element's start tag; "Undo" takes this back, and saving works as usual. A tap on an element without an action (such as an icon in a tile) selects the smallest element at that spot, "Select a larger area" the one around it. Elements whose tag contains Jinja, or that only a script creates, are changed in the code. So write an action into the tag where you can: one that a script sets there overrides what is picked in the editor. "Insert" adds a value (see [`data-widget-value`](#without-javascript-data-widget-value)) or a button: in "Code" at the cursor, else at the end of the element that fills the widget.

| `data-action` | Effect |
|---|---|
| `app:<package>` | Open an app, e.g. `app:com.whatsapp` |
| `app:@phone`, `app:@messages`, `app:@camera`, `app:@browser` | Open the device's default app for phone, SMS, camera or browser, so a template works on every device. Other names after `@` are invalid |
| `url:<uri>` | Open a link or deep link: `https:`, `tel:`, `sms:`, `mailto:`, `geo:`, app schemes such as `spotify:` |
| `intent` | Send any activity intent (see below) |
| `refresh` | Render the widget again |
| `url:ginko://settings` | Open the app's settings; `url:ginko://settings/location` opens the weather location dialog directly, `url:ginko://settings/values` the values from other apps, `url:ginko://permission/calendar` asks for calendar access, `url:ginko://permission/bluetooth` for access to Bluetooth devices |
| `ha:<domain>.<action>` | Home Assistant action, e.g. `ha:light.toggle` with `data-entity="light.kitchen"` |

```html
<div data-action="app:org.mozilla.firefox" aria-label="Firefox">
  <img src="/app-icon/org.mozilla.firefox" alt="" width="48" height="48">
</div>
<div data-action="url:tel:+49301234567" aria-label="Call Mom">Mom</div>
<div data-action="url:geo:0,0?q=Brandenburger+Tor" aria-label="Map">Map</div>
<div data-action="refresh" aria-label="Refresh">Reload</div>
```

### `intent`

| Attribute | Contents |
|---|---|
| `data-intent-action` | Required, e.g. `android.intent.action.DIAL` |
| `data-intent-data` | Optional, a URI |
| `data-intent-package` | Optional, package of the target app |
| `data-intent-class` | Optional, activity class; needs `data-intent-package`; `.Name` is appended to the package |
| `data-intent-extras` | Optional, a JSON object of strings, numbers and booleans. Whole numbers become `int` if they fit, otherwise `long`; decimals become `double`. |

```html
<div data-action="intent"
     data-intent-action="android.intent.action.SET_ALARM"
     data-intent-extras='{"android.intent.extra.alarm.HOUR": 7, "android.intent.extra.alarm.MINUTES": 30}'
     aria-label="Alarm 7:30">Alarm 7:30</div>
```

`app:`, `url:` and `intent` are resolved at render time. If that is not possible (app not installed, no default app, no app for the link, Home Assistant not set up), a tap shows a short hint and the widget is rendered again, so that an app installed in the meantime works on the next tap.

`url:` and `intent` only start activities of other apps. If a link or intent leads to Ginko itself (such as `data-intent-package="io.github.hazymorning.ginko"`), a tap only shows a hint: the tap acts on behalf of the app and could otherwise also open its internal screens with extras of the template's choosing, for example the confirmation before a Home Assistant action. A template reaches the app's screens through the `ginko://` links, and the app itself through `app:io.github.hazymorning.ginko`.

## Colors and sizes to change without code

"Design" in the editor lists the colors and sizes that a template keeps in CSS variables: those its `:root` rules define and the template uses with `var()`, as far as they are colors or lengths.

```css
:root {
  --background: var(--sys-surface-container-high);
  --text: var(--sys-on-surface);
  --radius: 24px;
  --pad: 16px;
}
@media (prefers-color-scheme: dark) {
  :root { --background: #202124; }
}
```

- **Names:** common ones get a label in the app's language: `--background` (also `--bg`, `--panel`, `--card`, `--surface`), `--text` (`--ink`, `--foreground`, `--fg`), `--accent`, `--control` (`--button`), `--tile`, `--symbol` (`--icon`), `--muted`, `--line`, `--border`, and the sizes `--radius`, `--pad`, `--gap`, `--title`, `--body` and `--label`. Any other variable goes by its own name: `--card-width` appears as "Card width".
- **Text on a color:** `--on-accent` is the color of what stands on `--accent`. If a new background makes such a color or the text hard to read, the app replaces it with a readable one, unless you chose it yourself.
- **Light and dark:** a system color applies to both themes as long as they share the variable. A color of your own applies only to the theme shown; for that, the app adds a `:root` rule in `@media (prefers-color-scheme: …)`.
- **Left to the code:** variables that Home Assistant fills in, and sizes that something else in the template decides at the size shown, such as a media query.

## Meta tags

```html
<meta name="widget-refresh" content="60">
```
Renders the template again at regular intervals. The value is in seconds, at least 60, and is rounded to whole minutes (90 becomes 2 minutes). While the screen is on and live updates are enabled, this happens in step with the system clock; otherwise about every 15 minutes. Without this tag, the template is only rendered again on events: placing or resizing the widget, saving in the editor, a tap on `refresh`, a reboot, an app update, a change of time, time zone or language, new system colors, new permissions, a new value from another app; at app start only widgets whose inputs have changed (also after a WebView update).

```html
<meta name="widget-async">
```
The template loads data on its own and calls `widget.done()` when finished. Without this tag, the page counts as ready once `load` has fired, the fonts have loaded and all images are decoded.

```html
<meta name="widget-async">
<div id="rate">…</div>
<script>
  fetch('https://api.example.org/rate.json')
    .then((response) => response.json())
    .then((data) => { document.getElementById('rate').textContent = data.value; })
    .finally(() => widget.done());
</script>
```
The request needs a permission for `api.example.org`: after the first attempt, the editor shows "Permission needed", and a tap on "Allow" allows the host for this template.

A page must be ready within **5 seconds**, with `widget-async` within **10 seconds**. Otherwise the widget keeps showing the last good image with an error badge. A tap on the badge shows the error with "Try again" and "Edit template", which opens the template in the editor with the error message.

## Home Assistant (optional)

If a template contains `{{` or `{%`, the app has Home Assistant render it as a Jinja template before showing it. You set this up in Settings: the app searches the network for Home Assistant, and you sign in with an administrator account on Home Assistant's login page. The app creates its own access token, which appears in your Home Assistant profile under Security and is deleted again when you sign out. Alternatively, you can enter a long-lived access token.

- Values from Home Assistant are HTML-escaped automatically (`{% autoescape true %}`): a state `<b>x</b>` appears as text. Mark intended HTML with `|safe`.
- If Home Assistant is not set up, such a template shows "Needs Home Assistant", unless it uses Home Assistant only optionally (see below).
- Every template gets the variable `entities`: the `data-entity` values that appear literally in the source and are valid entity IDs (`domain.name` of lowercase letters, digits and `_`), each once, in source order. This is how a template uses the entity you give an element in the editor.
- You allow Home Assistant data (`{{ }}`, `{% %}`, `/ha/…`) once per template in the editor, and likewise location and weather (`widget.location`, `widget.weather`), events (`widget.events`; Android then asks once for calendar access), Bluetooth devices (`widget.bluetooth`; Android then asks once for access to nearby devices) and values from other apps (`widget.values`; Ginko receives them from then on). `ha:` actions ask for confirmation on the first tap. With "Run this action without asking from now on", exactly this call then runs directly: the same action on the same entities with the same data (`data-data`); if the template changes any of these, the next tap asks again. Only the number of a stepper may change: for `climate.set_temperature` the permission covers any number in `temperature`, `target_temp_low` and `target_temp_high`, for `cover.set_cover_position` any number in `position`; if anything other than a number is there, every tap asks. In the editor, calls written literally on an element can be allowed in advance. Only actions on individually named entities of their own domain can be allowed (`light.turn_on` on `light.…`), and `all` only for lights, fans, climate, humidifiers, water heaters, media players, vacuums and lawn mowers. These ask on every tap:
  - Locks, alarm panels and valves, groups, and covers (`cover`) that are not blinds, shades, shutters, awnings, curtains or dampers (also when the device class cannot be determined), wherever they appear in the call; likewise scenes and cover groups that contain any of these. On every tap, the app looks up covers and scenes in Home Assistant before running the call.
  - Cross-domain actions (`homeassistant.toggle`), integration actions (`mqtt.publish`), `script.<name>`, and calls on devices, areas, floors, labels or (except for the domains listed above) `all`, whose members the app cannot see.

  Targets must be IDs: `entity_id` as a string (also comma-separated) or a list of strings, `all` only on its own; anything else (such as a JSON object) or a `target` object makes the action invalid.
- `/ha/…` loads images from Home Assistant, e.g. `<img src="/ha/api/camera_proxy/camera.front_door">`. The app fetches them with the token (GET only, image responses of up to 16 MB only). Apart from that, templates cannot reach the token. An image that comes too late for the page is replaced by its last copy, if there is one; a late image of up to 2 MB is kept in memory for the next render.
- Actions: `data-action="ha:<domain>.<action>"`, optionally `data-entity` and `data-data` (a JSON object with further data). With live updates on, the change reaches the widget right away through a `render_template` subscription; otherwise the app renders the widget again after about 0.5, 2 and 5 seconds until the result changes.
- "All lights off" can be undone: right before `ha:light.turn_off` with `data-entity="all"` (and no other target), the app asks Home Assistant which lights are on (not counting light groups) and has it remember them, with brightness and color, as the scene `scene.ginko_lights_before` (`scene.create`). `ha:scene.turn_on` with `data-entity="scene.ginko_lights_before"` turns exactly these lights back on. If no light is on, the scene from last time stays; Home Assistant keeps it until it restarts. If remembering fails, the lights still go off.
- In the editor, "When tapped" › "Home Assistant" gives an element an entity: lights, switches, fans, `input_boolean`, covers that are blinds, shades, shutters, awnings, curtains or dampers, media players, climate, humidifiers, sirens, automations and vacuums get `ha:<domain>.toggle`, scenes and scripts `turn_on`, buttons (`button`, `input_button`) `press`. All others (sensors, `binary_sensor`, weather, locks, alarm panels, groups, other `cover` entities such as garage doors, gates and doors, people …) are display only: the element gets only `data-entity` and `aria-label`, no `data-action`. A single tap never opens a lock, gate or door and never arms or disarms an alarm panel, not even with hand-written `ha:` actions. The app does not recognize switches or buttons that open a gate (such as a relay exposed as `switch` or `button`), though; for those, the confirmation shows the exact entity. If such an element later gets another action, `data-entity` stays; "Show nothing" removes it.

```html
{%- set kitchen = states.light.kitchen %}
<div data-action="ha:light.toggle" data-entity="light.kitchen" aria-label="Toggle kitchen light">
  Kitchen: {{ 'on' if kitchen.state == 'on' else 'off' }}
</div>
<div data-action="ha:light.turn_on" data-entity="light.kitchen" data-data='{"brightness_pct": 30}'>
  Dimmed
</div>
<img src="/ha/api/camera_proxy/camera.front_door" alt="Front door" width="160" height="90">
```

### Only when available: `widget-home-assistant`

```html
<meta name="widget-home-assistant" content="optional">
```
The template also works without Home Assistant. If Home Assistant is not set up or the template lacks the permission, the app shows the source unchanged: Jinja stays text and therefore belongs in a `<template>` element, which displays nothing. No "Needs Home Assistant", no waiting for the permission, no error badge. If Home Assistant fails, the template shows the last successful render if it is at most 30 minutes old (kept in memory only), otherwise the source; the editor names the error below the preview. After "unreachable", the app does not ask Home Assistant again for 2 minutes, so that a clock that renders every minute does not wait for a timeout each time; a tap on `refresh`, a change reported by live updates and new Home Assistant settings end the pause early. New settings also discard the remembered render. `widget.homeAssistant` tells whether Home Assistant rendered the document.

```html
<meta name="widget-home-assistant" content="optional">
<div id="temp" data-entity="sensor.living_room_temperature"></div>
<template id="ha">{{ {'temp': states(entities[0]) if entities else none} | tojson }}</template>
<script>
  if (widget.homeAssistant) {
    const ha = JSON.parse(document.getElementById('ha').content.textContent);
    if (ha.temp !== null) document.getElementById('temp').textContent = ha.temp + ' °C';
  }
</script>
```
Because of autoescape, the JSON arrives HTML-escaped; inside `<template>` the HTML parser decodes it again, so `content.textContent` is valid JSON.

## Built-in templates

The app comes with four templates, copied into the template list on first start. Their source is in `app/src/main/assets/templates/`. Each works in any size from 1 × 1: it picks a layout from `widget.width` and `widget.height`, measures its texts and leaves out what does not fit. They take their colors from the system, light and dark, with one accent color for what is on, now or a link, use its corner radius, 16 dp margins around text and Material Symbols, come in English and German, and show times with 24 hours or with AM and PM like the device (`widget.hourCycle`).

- **Weather** (`weather.html`): the temperature, the sky, the highest and lowest temperature of the day and, where a sentence fits, what is coming ("Rain from 3 PM"). From 2 × 2, also the next hours, in wide widgets as a curve with the chance of rain or snow, and in higher ones the next days. A tap refreshes it.
- **Next up** (`next.html`): the next event with its time and place, and as many of the ones after it as fit. Where few events leave room, the next seven days are at the bottom, with a dot for every event. A tap on an event or a day opens it in the calendar. The place of the next event shows the route to it, or opens the link if the place is one, such as that of a video call. From 3 × 2, the "+" button creates an event.
- **Smart Home** (`home.html`, Home Assistant optional): finds rooms, lights, temperatures, windows, doors and speakers on its own. Every room is a tile that switches its lights and has the accent color while they are on. The tile with the lamp turns all lights off, and back on afterwards; it can be given an entity or another action in the editor. From 3 × 2, the first tile says how warm it is and what is open, and the last one what is playing. An alarm for water, smoke or gas comes before everything else. In the template list, it shows a made-up home until Home Assistant is connected.
- **Tiles** (`tiles.html`, Home Assistant optional): tiles that fill the cells of the home screen grid (`widget.grid`): the date, the weather, the next alarm and notes. Those for the date and the weather show more in larger widgets. What you insert in the editor becomes a tile as well, and a tile that opens another app shows a symbol for it. A to-do list set in the template (`notes_list`) shows its open items on the notes tile.

The tap actions in their code are only defaults: what you pick under "When tapped" in the editor takes their place, and the scripts leave it alone.

Unchanged copies get the new design with app updates. Edited copies stay as they are and show “New version” in the template list, where they can be updated. "Reset to original" in the editor's menu brings back the design that comes with the app.

What saving, updating or reloading a template replaces stays under "Earlier versions" in the editor's menu, up to ten versions for each template.

## Limits

- A widget is an image: JavaScript runs only while rendering, and there are no animations, scrolling or input on the home screen. Tap areas stay where they were at the last render.
- Updates every minute and live data from Home Assistant only while the screen is on (a service with a notification), otherwise about every 15 minutes.
- The attributes of an action may total at most 4096 bytes, imported templates at most 1 MB.
- Home Assistant requires an administrator account; after restoring from a backup, you have to sign in again.
- For very large widgets, the app first leaves out the second theme variant and then further sizes, because of the memory limit in Android 17.
- On some devices, the hidden display the app renders on delivers no image; the app then draws the page in software. There, what only the graphics chip draws, such as canvas drawings, WebGL and video, stays empty.

## Security

Templates run JavaScript. They have no access to files, other apps or the Home Assistant token. Anything beyond their own page is allowed per template: Home Assistant data, location and weather, events, Bluetooth devices, values from other apps, individual internet hosts and Home Assistant actions. Without a permission, a Content Security Policy and the app itself block all connections to other hosts, and WebRTC is disabled. When you reload a template from its URL, it loses its permissions for internet hosts, actions, location, events, Bluetooth devices and values from other apps. In "Design", the editor lists what each tap area does.

A template is still not fully isolated: a tap can open any other app and send it any intent. So only import templates from sources you trust; imports from a URL work over https only. What the app processes overall and where data goes is described in [PRIVACY.md](PRIVACY.md).
