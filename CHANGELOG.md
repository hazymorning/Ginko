# Changelog

## [0.6.0] - 2027-01-02

### New

- **A new design** for Weather, Next up, Smart Home and Tiles, for every size from 1 × 1. Templates you have edited stay as they are.
- **Weather** says what is coming, like "Rain from 3 PM".
- **Next up** lists the next days, shows the week at a glance and opens the route to an event or its video call.
- **Smart Home** has a tile for the lights in each room, also in small sizes, and one that turns them all off.
- **Tiles** show the date and your next alarm.
- **Values from other apps**, like Tasker or MacroDroid, in your widgets. You turn this on in Settings.

### Better

- **Times** in the built-in widgets follow your phone, with 24 hours or with AM and PM.
- **Signing out of Home Assistant** also deletes the stored images of its widgets.

### Fixed

- **Smart Home** shows rooms and music again in large sizes.
- **Widgets** no longer show an error when Android ends their renderer between two updates.
- **Templates** can no longer leave data for each other or contact a host without your permission.

## [0.5.0] - 2026-12-27

### New

- **Design** in the editor changes colors, corners, spacing and tap actions without code.
- **Code** in the editor has the whole screen for itself, with search and replace.
- **Insert** adds values and buttons from a list, like the time, the weather or your next event.
- **Bluetooth devices** and their battery levels, for templates you allow to see them.
- **Charging, storage, connection and ringer mode** for your templates.
- **Earlier versions** of each template to go back to.

### Better

- **Tap actions** you choose now count in every built-in widget.
- **Weather** refreshes with a tap instead of opening a web search.
- **Next up** shows when an event starts, as a countdown had to be redrawn every minute.
- **Clock & Apps** no longer comes with the app. The ones you have keep working.

### Fixed

- **Template names** are readable in the dark theme.
- **Script errors** name the right line of the template.
- **Home Assistant images** no longer stay away until the app restarts.
- **Templates** can no longer read each other's cookies.

## [0.4.0] - 2026-12-21

### New

- **The editor** shows templates at the sizes your widgets really have, also in landscape, and warns when text gets cut off.

### Better

- **Built-in templates** fit their text at every size.
- **Template previews** show the size a new widget gets.
- **Loading and setup messages** sit in the middle of the widget and fit every size.

## [0.3.2] - 2026-12-20

### New

- **Diagnostic info** in Settings, to copy into a bug report.

### Fixed

- **Widgets and previews** no longer fail on some phones with Android 12 or 13.

## [0.3.1] - 2026-12-18

### Better

- **Error messages** say more clearly what went wrong.
- **Slow Home Assistant images** no longer hold up a widget, which shows their last copy instead.
- **Large templates** load and highlight faster.

### Fixed

- **Widgets and previews** no longer fail on some phones with "Couldn't capture the template's image".
- **Templates** reach Home Assistant only with your permission, also with live updates on.
- **Widgets restored from a backup** keep the right template.
- **Full storage** no longer crashes the app.

## [0.3.0] - 2026-12-02

### New

- **Windows and doors** in the Smart Home widget, with a warning when one is open.
- **Music** in the Smart Home widget, with play and pause.

### Better

- **Smart Home** got a new, calmer design.
- **Room tiles** no longer ask for confirmation on every tap.

## [0.2.0] - 2026-12-01

### New

- **Tiles widget** with clock, calendar, notes and weather.
- **Copy and paste** in the editor.

### Better

- **Widgets** got reworked and look a lot cleaner.
- **Smart Home** shows room temperatures and which lights are on.
- **Weather** shows the next few hours in the small size.

### Fixed

- **Older widgets** now get the new design too.
- **Long names** no longer get cut off.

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
