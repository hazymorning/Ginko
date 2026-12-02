# Changelog

## [0.2.0] - 2026-12-01

- New widget Tiles: app tiles, one in each cell of your home screen and as large as a widget of one cell, so they line up with the icons and widgets around them. The calendar shows today's date, notes the open items and the weather tile the sky now.
- Widgets know the home screen grid: Ginko works out the cells and the space between them from the widgets you placed, and templates get them as `widget.grid`.
- All built-in widgets: an opaque surface with a fine edge, the system's corner radius, the margins of Google's widget layouts (16 dp around text, 12 dp around tiles and buttons), inner corners that follow the outer ones, buttons and tiles that take taps over at least 48 dp, three surface colors, one set of text sizes, one family of filled symbols, and large numbers of the same size in widgets of the same height.
- Smart Home: the temperature inside sits in a pill at the top, with the weather outside where there is room; one row high it is the first tile. The status says "Away · 22 lights on" on one line.
- Smart Home: tiles show their symbol beside the name and state, in two columns on wider widgets and as many rows as fit. Lights say how bright they are, rooms how many of their lights are on, scenes like "Kitchen | Evening" read "Evening" with the room below, and names like "hallway_lights" read "Hallway lights".
- Smart Home: the status shows problems with a symbol; tiles that are on are filled in the accent, tiles at rest sit on a lighter surface, and long names take two lines instead of being cut off.
- Weather: at 2 × 2 the sky in words with the high and low below the temperature and the next hours in four columns; the chart's hours at even steps across its width, the curve over its full height, highs and lows at their point.
- Clock & Apps: at 2 × 1 the date below the time, both in the middle; at 3 × 1 the date on one line beside it; at 4 × 1 the app buttons keep the same space above, below and to the right; two cells wide, the app buttons fit.
- Next up: in one row, all-day events show their weekday and date like a calendar page, and a place that does not fit whole is left out instead of being cut off behind the time. At 4 × 1 the time sits below the title, and the "+" button no longer narrows the title.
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
