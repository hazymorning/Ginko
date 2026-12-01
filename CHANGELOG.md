# Changelog

## [0.2.2] - 2026-12-01

- Smart Home measures its space, so tiles are never cut off, also in small 2 × 2 cells. It leaves contact sensors out of the status, lists the scenes used last first, and its house shows up to four rooms as windows that light up with their lights.
- Settings are calmer: one short line per setting, version and update in one row, the licenses behind a tap.
- The template list is titled "Templates" and says plainly how many widgets use each template.
- New icon colors.

## [0.2.1] - 2026-12-01

- The icon is a richer, cooler leaf green, and its shapes sit on whole pixels, so their edges stay sharp at small sizes.

## [0.2.0] - 2026-12-01

- German translation of the app and the built-in widgets.
- Updates inside the app: Settings shows when a new version is out and installs it. Ginko asks GitHub once at each start, which you can turn off.
- The template list shows sample data until you choose a location, allow calendar access or connect Home Assistant, so each widget shows what it is before it is set up.
- Smart Home is rebuilt around shortcuts: a drawn house with the room temperatures, one tile to turn all lights off and back on, and rooms and scenes as tiles, from 1 × 1 to 4 × 4.
- Weather: a tap opens the forecast for the place in the browser. Narrow, tall widgets show the coming days without cutting them off.
- Clock & Apps: a tap on the date opens the calendar at today. At 4 × 1, time, date and two apps share one row; tall, narrow widgets add the next alarm, the battery and the room temperature.
- Next up: tall, narrow widgets add the time and the event after it, and "After that" no longer shows an all-day event of today.
- The icon is now leaf green.

## [0.1.0] - 2026-12-01

First release.

- Home screen widgets built from HTML, CSS and JavaScript, at any size from 1×1 up.
- Four built-in widgets: Clock & Apps, Weather, Next up and Smart Home.
- Editor with live preview. Tap an element in the preview to choose what a tap on the widget does: open an app, a link or a phone number, or run a Home Assistant action.
- Widgets can show the weather for a location you choose, your upcoming calendar events and your wallpaper colors. They follow dark mode and can refresh every minute while the screen is on.
- Home Assistant: finds your server on the local network, signs in with your account and shows live states. An action asks before it runs until you allow it; locks, alarms and garage doors ask every time.
- Templates get internet access, location, calendar or Home Assistant only with your permission, which you can review and withdraw at any time.
- Import templates from a file or link and share your own.

Requires Android 12 or newer.
