# Privacy and security

What data Ginko processes, where it goes and what stays on the device. Before every release, `scripts/privacy-check.sh` checks the release APK for permissions, exported components, backup rules, tracker libraries and every URL it contains.

## Summary

- No account, no ads, no libraries for analytics, tracking or crash reporting. The app sends no data to the developer.
- The app itself connects only to Open-Meteo (weather and location search), to your own Home Assistant, to the hosts you allow a template, when importing, to the URL you enter, and to GitHub for its own updates.
- Everything else stays on the device.

## What goes where

### Weather

- **What:** latitude and longitude of the chosen location, rounded to two decimal places; the requested point is at most about 800 m from the location. In addition, the requested fields, `timezone=auto` and `forecast_days=7`. The name of the location is not sent. As with any connection, the server sees the IP address. The app sends no cookies (OkHttp without a cookie jar) and sends `okhttp/5.5.1` as its User-Agent.
- **Where:** `https://api.open-meteo.com/v1/forecast`.
- **When:** only when a location is set in Settings and a widget or preview renders a template with the location and weather permission; at most every 30 minutes for all widgets together, and after a failure not again for 5 minutes (a tap on `refresh` tries again at once).
- **At Open-Meteo:** no key, no account. According to its terms (open-meteo.com/en/terms), Open-Meteo may log the IP addresses and coordinates of requests and deletes the logs after 90 days. The weather data is licensed under CC BY 4.0; the attribution is shown in the location dialog.

### Location search

- **What:** the text you type (at least two characters, after a 400 ms pause in typing), the device language (such as `language=en`) and `count=8`.
- **Where:** `https://geocoding-api.open-meteo.com/v1/search`.
- **When:** only while you type in the location dialog.

### Current location

- Only after a tap on "Use current location", once, never in the background. Permission: approximate location (`ACCESS_COARSE_LOCATION`).
- The app rounds latitude and longitude to two decimal places and stores the location only on the device.
- On Android 13 and later, the system's Geocoder provides the name of the location; it gets the rounded coordinates. Whether it asks an online service for this, and which one, is up to the system, not the app.

### Events

- Permission `READ_CALENDAR`. Android asks for it when you give a template the events permission in the editor, or tap "Show events" in a calendar widget.
- The app reads the events of the visible calendars from now until 7 days from now that have not ended yet, without canceled events and declined invitations, at most 30: ID, title, start, end, all-day flag, color, location and calendar name (for accounts often an email address).
- The app passes them only to templates with the events permission (`widget.events`) and does not store them separately; they are part of the last rendered widget image (see [On the device](#on-the-device)).
- They reach the network only if a template with this permission has also been allowed an internet host, or through the paths under [What remains possible](#what-remains-possible).

### Bluetooth devices

- Permission `BLUETOOTH_CONNECT`, which Android calls "Nearby devices". Android asks for it when you give a template the permission for Bluetooth devices in the editor, or tap an area of a widget with the link `ginko://permission/bluetooth`.
- The app reads the paired devices that are connected: name, kind (such as headphones or watch) and battery level. It does not search for devices, does not connect to any, and does not pass on their addresses.
- Whether a device is connected and how full its battery is, Android tells only through functions it keeps for its own apps (`BluetoothDevice.isConnected()` and `getBatteryLevel()`). They need the same permission, and the app reads nothing else through them.
- With the permission, Android also tells the app when a device connects or disconnects. The app then updates the widgets that show devices.
- The app passes the devices only to templates with the permission (`widget.bluetooth`) and does not store them separately; they are part of the last rendered widget image (see [On the device](#on-the-device)).
- They reach the network in the same ways as events.

### Values from other apps

- Off until you turn on "Receive values" in Settings or give a template the permission for such values in the editor. While it is off, the app ignores what other apps send and stores none of it.
- While it is on, any app on the device can send values: names with a text, a number, or true or false. The app stores the name, the text and the minute in which it arrived, for up to 100 values with up to 10,000 characters each. No other app can read them.
- "Values from other apps" in Settings shows all of them. There you can delete them one by one or all at once; turning off "Receive values" deletes all of them, too.
- The app passes values only to templates with the permission: those that an element of the template names, or all of them if a script uses `widget.values`. They are part of the last rendered widget image (see [On the device](#on-the-device)).
- They reach the network in the same ways as events.

### Home Assistant (optional)

- **Stored:** URL, token (encrypted, see [Safeguards](#safeguards)), and the account name if you signed in on the login page.
- **Sent**, only to the configured address:
  - from templates with the Home Assistant permission, the part from the first to the last Jinja marker (`{{`, `{%`, `{#`) for rendering (`POST /api/template`, with the variable `entities`); HTML, CSS and scripts before and after it stay on the device,
  - actions after a tap (`POST /api/services/<domain>/<action>` with entity and data); for covers and scenes, first a query of their state (`GET /api/states/<entity_id>`) for device class and members; before "all lights off" (`light.turn_off` with `all`), a query for the lights that are on (`POST /api/template`) and the creation of the scene `scene.ginko_lights_before` with these lights (`scene.create`), so that another tap can turn them back on (Home Assistant keeps the scene until it restarts),
  - image requests from templates (`/ha/…`, GET only; only image responses reach the page),
  - over the WebSocket API: authentication with the token, subscriptions to the same Jinja parts while the screen is on, and the list of entities for the editor.
- **Sign-in:** Home Assistant's login page runs in a WebView inside the app; its navigation is limited to the configured host, and username and password go only to Home Assistant. When you leave the login page, the app deletes what it stored in the WebView, such as cookies. The app creates an access token named "Ginko (device model, date and time)" in Home Assistant; "Sign out" deletes it there again, and the app forgets the token, what Home Assistant rendered and its images.
- **Discovery:** in Settings, the app searches the local network for 15 seconds via Zeroconf (`_home-assistant._tcp`); these queries stay in the local network.
- **Redirects:** the app follows no redirects from Home Assistant; the token stays with the configured server.

### Templates with internet access

- If you allow a template a host, its WebView loads whatever the template requests from that host over https and wss, and the template can send whatever it sees to that host. The host can set no cookies: the WebView refuses those of other sites, and the app turns off partitioned ones. Without the permission, the app blocks such connections (see [Template sandbox](#template-sandbox)).
- In its Data safety section, Google Play also counts data that a WebView controlled by the app sends from the device as collected by the app (support.google.com/googleplay/android-developer/answer/10787469). In Ginko, the widgets' WebViews reach only their own origin, whose requests the app answers itself, Home Assistant through the app (with permission), and the hosts allowed for the respective template. The sign-in WebView shows only pages of the configured Home Assistant. The app is currently not distributed through Google Play.

### Import and sharing

- **Import from a URL:** one request to that URL over https, with no redirect to http, only after a tap on "Import". Import from a file uses the system's file picker.
- **Sharing:** the app puts a copy of the template in its cache (`cache/shared/`) and gives the chosen app read access to it.

### Updates

- **What:** a `GET` request for the app's newest release, without cookies and without an account. As with any connection, GitHub sees the IP address; the app sends `okhttp/5.5.1` as its User-Agent. The app downloads the release's APK only if it is newer than the installed version and you tap "Install" or "Install update".
- **Where:** `https://api.github.com/repos/hazymorning/Ginko/releases/latest`; the APK from `https://github.com/hazymorning/Ginko/releases/download/…`, which GitHub redirects to its file host. The app downloads nothing outside this path on github.com, only over https, and at most 64 MB. GitHub shows publicly how often each APK was downloaded, not by whom.
- **When:** once at each start of the app, when it comes to the front, if "Look for updates at start" is on in Settings (it is by default); otherwise only after a tap on "Look for updates". Never in the background.
- **Installing:** before the app hands the APK to Android's installer, it checks that the APK has exactly the size GitHub names, has Ginko's package name and is signed with one of the installed app's certificates; otherwise it deletes the APK. Android asks before it installs. The download stays in `cache/update/` until the next start of the app.

### System WebView

- **Metrics:** the app opts out of the WebView's upload of anonymous diagnostic data to Google (`android.webkit.WebView.MetricsOptOut`).
- **Safe Browsing:** the Android default, unchanged. How Safe Browsing checks URLs is up to the WebView and system services, not the app.

## On the device

| Location in app storage | Contents | Backup |
|---|---|---|
| `files/datastore/settings.json` | Live updates on or off; looking for updates at start on or off; the view the editor was last in; Home Assistant: URL, encrypted token, account name; weather location (name, coordinates, region) | never |
| `files/templates/*.html` | Template sources | cloud backup, only end-to-end encrypted; device transfer |
| `files/versions/<template id>/` | Up to ten earlier versions of each template's source, for "Earlier versions" in the editor | never; versions of a deleted template are deleted at the next start of the app |
| `files/datastore/templates.json` | Names, source URLs, modification times and permissions of the templates | like the templates |
| `files/datastore/widgets.json` | Which widget shows which template, checksum of the last render inputs | like the templates |
| `files/datastore/values.json` | Values from other apps: whether receiving them is on, and for each value its name, its text and when it arrived | never; the values are deleted when you turn off receiving them |
| `files/datastore/*.unreadable` | Copy of `settings.json`, `templates.json`, `widgets.json` or `values.json`, only if the app could not read the file and started over with an empty one | never |
| `files/weather.json` | Last forecast with its location, used for at most 24 hours | never; deleted when you choose another location or none |
| `no_backup/snapshots/<widget id>/` | Last successful widget images (PNG) with tap areas; they show what the widget showed, such as events, Bluetooth devices or values from Home Assistant and other apps | never; deleted when the widget is removed, or when it needs Home Assistant and you have signed out |
| `cache/shared/` | Shared templates | never; the system clears the cache when storage runs low |
| `cache/update/` | The downloaded update (APK) | never; deleted at the next start of the app |
| `databases/` (WorkManager) | Pending work, for Home Assistant actions with service, entity and data | never |
| The app's WebView profile | Databases and files that a template stored, until the next render; the cache for hosts allowed for templates. What the Home Assistant login page stored is deleted when you leave it | never; all of it is deleted on "Sign out" and after an update of the app |
| Android Keystore | AES key `home-assistant-token`; it never leaves the Keystore | never |

While its process runs, the app keeps the decrypted token, rendered Home Assistant templates and images from Home Assistant in memory, until you sign out or connect to another server. It also keeps a record of its last 20 renders there: when each ran, its size and theme, whether it reused a WebView, how long its steps took, how many draws and frames it counted, the state of the hidden display, how far it got and the type of an error that stopped it, without template content. "Copy diagnostic info" in Settings copies this record to the clipboard, together with the app version and package name, the Android version, the WebView package and version, the device maker and model, whether battery saver is on, and how many values from other apps there are if receiving them is on; the app sends none of it.

The backup rules (`res/xml/data_extraction_rules.xml`) include only `templates/`, `templates.json` and `widgets.json`. Settings are never backed up; only this device's key could decrypt the token anyway.

## Permissions

The list is complete; `scripts/privacy-check.sh` fails as soon as the release APK requests another permission.

| Permission | Purpose | When requested |
|---|---|---|
| `INTERNET` | Weather, location search, Home Assistant, hosts allowed for templates, import, updates | at install |
| `ACCESS_NETWORK_STATE` | Kind of connection for templates (`widget.network`), WorkManager (library for background work) | at install |
| `ACCESS_LOCAL_NETWORK` | Android 17: Home Assistant and its discovery in the local network | at runtime, in Settings when searching, testing or signing in |
| `ACCESS_COARSE_LOCATION` | Approximate location as the weather location | at runtime, after a tap on "Use current location" |
| `READ_CALENDAR` | Events for templates with the permission | at runtime, when allowing events in the editor or after a tap on "Show events" in a calendar widget |
| `BLUETOOTH_CONNECT` | Connected Bluetooth devices for templates with the permission | at runtime, when allowing Bluetooth devices in the editor or after a tap on a link `ginko://permission/bluetooth` |
| `QUERY_ALL_PACKAGES` | `app:` actions and `/app-icon/` for any installed app, default apps for phone, SMS, camera and browser | at install |
| `HIDE_OVERLAY_WINDOWS` | Hide other apps' overlays over the confirmation for Home Assistant actions | at install |
| `REQUEST_INSTALL_PACKAGES` | Hand a downloaded update to Android's installer, which asks before it installs | at the first update, Android asks you to allow installing unknown apps from Ginko |
| `POST_NOTIFICATIONS` | Notification for live updates | at runtime (Android 13 and later), after placing a widget that needs it |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | Live updates while the screen is on | at install |
| `RECEIVE_BOOT_COMPLETED` | Render widgets after a reboot (also WorkManager) | at install |
| `WAKE_LOCK` | WorkManager | at install |
| `io.github.hazymorning.ginko.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | androidx.core: signature permission that protects non-exported receivers registered at runtime | at install; only apps with the same signature get it |

No permission for precise location, background location, searching for Bluetooth devices, contacts, storage, camera or microphone.

## Exported components

Other apps can reach only these components:

- `ui.MainActivity`: start from the launcher (`MAIN`/`LAUNCHER`), no other filters. Like any launchable activity, it accepts extras and data from any app: with them it opens the settings or, given the random ID (UUID) of a template, that template's editor with a supplied message.
- `widget.ConfigureActivity`: `APPWIDGET_CONFIGURE` for the launcher; it accepts only widget IDs of this app.
- `widget.WidgetProvider`: the system's widget broadcasts.
- `update.SystemEventReceiver`: responds only to protected system broadcasts (reboot, app update, time, time zone, language, removed app, Bluetooth device connected or disconnected), which only the system can send; it ignores other actions.
- `update.ValuesReceiver`: `io.github.hazymorning.ginko.SET_VALUES` from any app, for [values from other apps](#values-from-other-apps). It can only set and delete values, returns nothing to the sender, and does nothing while receiving values is off.
- `SystemJobService` (WorkManager), only for callers with `BIND_JOB_SERVICE`, that is, the system; `DiagnosticsReceiver` (WorkManager) and `ProfileInstallReceiver` (androidx.profileinstaller), only for callers with `DUMP`, that is, the system and adb.

The other 12 components are not exported, among them `ActionReceiver`, `UpdateResultReceiver` (Android's answer to an update's installation), `WidgetErrorActivity`, `HaActionActivity`, `AccessActivity`, `LiveUpdateService` and the `FileProvider`.

## Tap actions

- All PendingIntents of tap areas are immutable (`FLAG_IMMUTABLE`) and unique per widget and area. Two callbacks are mutable, because the answer is filled in from outside, and both go explicitly to receivers that are not exported: for "Add to home screen", the launcher adds the new widget's ID, and `ActionReceiver` only binds widgets of this app that do not have a template yet; for an update, Android adds the result of the installation for `UpdateResultReceiver`.
- `url:` and `intent` only start activities of other apps; if they lead to Ginko itself, the tap only shows a hint.
- The built-in templates open web pages in one case only: if the place of an event is a link, such as that of a video call, a button in the Next up widget opens it. If it is a place, the button hands it to your maps app. Both happen only when you tap the button.
- A tap on the Weather widget, or on the weather tile of the Tiles widget, refreshes it, or opens the location setting while no location is set, unless you choose another action in the editor.
- The app turns `ginko://` links into explicit intents; no intent filter declares the scheme.
- `ha:` actions ask for confirmation before they run, unless the template has been allowed exactly this call: action, entities and data (only for `climate.set_temperature` and `cover.set_cover_position`, any number as temperature or position). The permission is checked again at the tap. Only actions on individually named entities of their own domain can be allowed, and `all` only for lights and similar entities that open nothing; cross-domain actions, integration actions and actions on devices, areas, floors or labels always ask.
- Locks, alarm panels, valves, groups and covers that are not blinds or similar ask on every tap and cannot be allowed, even if they only appear in the data or are members of a scene or cover group. The app looks up covers and scenes in Home Assistant right before running the call (at most twelve; with more, the call counts as security-relevant). If Home Assistant cannot be reached at that point, a direct tap does not run, and the permission stays. Targets that Home Assistant could read differently from the app (such as a JSON object as `entity_id`) make an action invalid.
- The confirmation shows the action first, with the warning right below it, then targets and data (in a separate scrollable box, invisible characters as `\uXXXX`) and the template's name; names are kept to one line, without invisible or direction-changing characters. "Run" responds only once the check has finished and half a second has passed, so that a double tap on the widget triggers nothing; other apps' overlays are hidden. An interrupted call is never repeated, not even a confirmed one: neither by WorkManager nor by OkHttp, which would otherwise send a request again after a dropped connection.

## Template sandbox

Templates run in an off-screen WebView:

- JavaScript is on, because templates need it. File access, content access and geolocation are off. There is no JavaScript interface to the app (`addJavascriptInterface`); the only bridge is `addWebMessageListener`, limited to the page's own origin and the main frame, and it accepts only the page's ready message.
- Navigation (links, forms, `location`) is blocked. Mixed content is never allowed (the default).
- The app does not enable WebView debugging (no call to `setWebContentsDebuggingEnabled`); the release APK is not debuggable.
- Content Security Policy, as a header of the page and as a meta tag:
  `default-src 'none'; script-src 'self' 'unsafe-inline' 'unsafe-eval'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; font-src 'self' data:; media-src 'self' data: blob:; connect-src 'self'; worker-src 'none'; form-action 'none'; base-uri 'none'; require-trusted-types-for 'script'; trusted-types default`.
  Each allowed host is added as `https://<host>` to the source lists and as `wss://<host>` to `connect-src`.
- Request filter in `shouldInterceptRequest`: the app answers requests to other hosts with 403 unless the host is allowed, `/ha/` only with the Home Assistant permission, and unknown paths of the page's own origin with 404. The app answers requests to its own origin `https://appassets.androidplatform.net` itself; none of them go to the network.
- `/app-icon/` serves icons only for apps the template names, as an `app:` action or an `/app-icon/` address; for any other app it answers 404, as for an app that is missing. That way a template cannot probe which apps are installed.
- A document-start script (`page-guard.js`) removes `RTCPeerConnection`, `webkitRTCPeerConnection` and `RTCDataChannel`. A WebView that does not support such scripts renders no templates.
- Resource hints (`preconnect`, `dns-prefetch`, `prerender`) and speculation rules look up names, open connections or load pages without the policy or the request filter seeing them; a template could write data into such names. The app removes them from the markup (`PageGuard`) and from everything scripts insert: every HTML string passes through the only allowed Trusted Types policy, also in methods that would sanitize it instead (such as `setHTML`), and the DOM functions that set `rel` or `type` are guarded. Methods that take HTML in pieces (such as `streamHTML`) are removed, and `XMLHttpRequest` returns no documents. There are no frames, objects or embeds, because their new window would bring unguarded functions (`<iframe>` becomes `<xmp>`); `document.write` has no effect. In Chromium 159, whose Blink engine the WebView also uses, 104 of 108 tested techniques triggered a hint without this protection, and none with it, just as in 15 other versions from 113 to 162.
- Headers `X-DNS-Prefetch-Control: off`, `Referrer-Policy: no-referrer`, `Cache-Control: no-store`.
- All templates share the page's origin, but none finds what another one left there: before every render, the app deletes the origin's databases and files and the WebView's history, and `page-guard.js` clears `window.name` and `sessionStorage`. Templates have no `localStorage`, cookies, Cache Storage, storage buckets or workers.
- Permissions per template: Home Assistant, location and weather, events, Bluetooth devices, values from other apps, individual internet hosts, individual Home Assistant actions. The built-in templates get their permissions when they are installed. "Reload" from the URL keeps only Home Assistant.

### What remains possible

- With an allowed host, a template can send everything it sees: its source, the `widget.*` data it has been allowed, and what every template gets without a permission: time, language, battery level and charging, next alarm, free storage, kind of connection, ringer mode, widget size, dark mode, and whether an app it names is installed (`/app-icon/` answers 404 for missing ones).
- An allowed host can recognize the device without cookies, by its IP address or by a file it leaves in the WebView's cache.
- A tap can open any other app and send it any intent with extras.
- Templates use the system WebView; WebView vulnerabilities are fixed by updates of the WebView, not of the app. A new way around the request filter that a future WebView version opens is only closed by an app update.

## Safeguards

- **Token:** encrypted with AES-256-GCM, with the key in the Android Keystore, decrypted only off the main thread and then kept in memory until you sign out. It never appears in URLs, only in the `Authorization` header and in the authentication message of the WebSocket API; `HaConnection.toString()` leaves it out; the app's code contains no log calls; error messages are built from status codes and the messages of the network library, which do not contain headers.
- **Transport:** Open-Meteo, imports, updates and templates use https only (for templates enforced by the policy and the mixed-content block). Home Assistant over http only to addresses in the local network or on the device, checked on every connection right before it is established; Settings already reject http addresses outside the local network when they are entered. The Network Security Config allows cleartext (for Home Assistant in the local network) and trusts system and user certificates (for Home Assistant with its own CA); the app bundles no certificates or pins of its own.
- **Data minimization:** weather requests with two decimal places; current location only approximate, only after a tap, stored rounded; events, Bluetooth devices, values from other apps and the weather location only for templates with the permission.
- **No trackers:** no analytics, advertising or crash-reporting libraries; WebView metrics opted out; release build with R8, not debuggable.
- **Components:** no exported deep links; `url:` and `intent` taps never start the app's own components.
- **Backup:** only templates and widget assignments, to the cloud only end-to-end encrypted.

## Known limitations

- **`QUERY_ALL_PACKAGES`:** `app:` actions and `/app-icon/` work for any installed app a template names; a fixed list in `<queries>` could not do that. The app is not distributed through Google Play, where this permission would need a justification.
- **Cleartext and user certificates:** Home Assistant often runs over http in the local network or with its own CA. The Network Security Config cannot express address ranges; the check in the code protects the token. A certificate the user installed, for example one from device management, can therefore also be used to read the app's https traffic.
- **http on other networks:** `http://192.168.1.10:8123` is a local address on every network. If another device has this address on someone else's network (hotel Wi-Fi, for example), the token goes to that device unencrypted. Only https or a VPN protects against this.
- **`WidgetProvider` is exported,** as the widget system requires. `APPWIDGET_UPDATE` is not a protected broadcast: any app can use it to trigger renders, at most one per 0.5 seconds and widget.
- **`ConfigureActivity` is exported,** as the launcher requires. Other apps can open the settings of an existing widget; only the user can change them.
- **`MainActivity` extras:** other apps can open the settings and, with the ID of a template, its editor with a message.
- **`widget.location`** contains the coordinates of the chosen location: the center of a place found by search, or the current location, already rounded.
- **Calendar name in `widget.events`:** it can be an email address and goes only to templates with the events permission.
- **Device names in `widget.bluetooth`:** they can contain a person's name and go only to templates with the permission for Bluetooth devices.
- **Any app can send values** while receiving them is on, including wrong ones, and replace or delete those of another app or take up all 100 places: Android tells Ginko who sent a value only if the sender allows it. The app shows values as text, never as HTML. A script that puts one into the page as HTML (`innerHTML`) lets the sender run code in the template, with its permissions.
- **Data without a permission:** every template gets the time, language, battery, next alarm, free storage, kind of connection (never the name of a Wi-Fi network), ringer mode and whether an app it names is installed (`/app-icon/`) for its basic functions; this data could reach the network only through an allowed host or the paths under [What remains possible](#what-remains-possible).
- **Safe Browsing** stays on, because it also checks hosts that templates are allowed to load from.
- **Shared copies in the cache** are not deleted right away, because the receiving app often reads them later, for an email draft, for example.
- **The Home Assistant token is valid for ten years,** like Home Assistant's own long-lived tokens; "Sign out" deletes it.
- **Switches, buttons, scripts and automations that open something** (such as a gate relay exposed as `switch` or `button`, or a script that unlocks the front door) are not recognized by the app; they can only be allowed one at a time, with the exact entity in view. The same goes for a gate behind a roller shutter module that reports itself as `shutter`.
