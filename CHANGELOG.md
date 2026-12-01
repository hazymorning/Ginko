# Changelog

## [0.2.0] - 2026-12-01

- New widget Tiles: app tiles, one in each cell of your home screen and as large as a widget of one cell, so they line up with the icons and widgets around them. The calendar shows today's date, notes the open items and the weather tile the sky now.
- Widgets know the home screen grid: Ginko works out the cells and the space between them from the widgets you placed, and templates get them as `widget.grid`.
- All built-in widgets: the same padding at every size, inner corners that follow the outer ones, one set of text sizes, and large numbers of the same size in widgets of the same height.
- Smart Home: lamps show their own color with the brightness as a dial along their edge, rooms say how many of their lights are on, and scenes like "Kitchen | Evening" read "Evening" with the room below.
- Smart Home: the status warns when nobody is home but lights are on and shows problems with a symbol, next to the weather outside.
- Smart Home: a cleaner house with room temperatures tinted cool or warm. One row high, the indoor temperature is a tile beside the others, and long names take two lines instead of being cut off.
- Clock & Apps: at 2 × 1 the date below a larger time; two cells wide, the app buttons fit.
- Next up: a place that does not fit whole is left out instead of being cut off behind the time.
- Editor: copy the code, replace it with the clipboard, type symbols that phone keyboards hide, and keep the indentation on new lines.

## [0.1.0] - 2026-12-01

First release.

- Home screen widgets built from HTML, CSS and JavaScript, at any size from 1 × 1 up.
- Four built-in widgets: Clock & Apps, Weather, Next up and Smart Home. Until a location, calendar access or Home Assistant is set up, the template list shows them with sample data.
- Smart Home: rooms and scenes as tiles, one tile to turn all lights off and back on, and a house with the room temperatures.
- Editor with live preview. Tap an element in the preview to choose what a tap on the widget does: open an app, a link or a phone number, or run a Home Assistant action.
- Widgets can show the weather for a location you choose, your upcoming calendar events and your wallpaper colors. They follow dark mode and can refresh every minute while the screen is on.
- Home Assistant: finds your server on the local network, signs in with your account and shows live states. An action asks before it runs until you allow it; locks, alarms and garage doors ask every time.
- Templates get internet access, location, calendar or Home Assistant only with your permission, which you can review and withdraw at any time.
- Import templates from a file or link and share your own.
- Updates install from inside the app.
- In English and German.

Requires Android 12 or newer.
