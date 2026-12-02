# Contributing

## Language

- Plain English, short sentences, no marketing words.
- Written for people who don't code, unless it's for template makers.
- German texts are written in German, not translated word by word.

## Release notes

CHANGELOG.md gets one section per release, written when the release is made. It says what changed for users since the last release, not how it got there.

Sections are `### New`, `### Better` and `### Fixed`, with lines like:
`- **Tiles widget** with clock, calendar, notes and weather.`

## Releases

- Only the maintainer starts a release, for a new version number.

## Commits

- One change per commit, with a short subject like "Fix cut-off names in Smart Home".
- No body unless the reason isn't obvious.

## Code

- Comments only where the code can't explain itself, one line each.
- `spotlessCheck`, `lint` and the unit tests pass before every push.

## Built-in widgets

- 16 dp margin around text, 12 dp around buttons and tiles.
- The system's corner radius; inner corners are the radius minus the margin.
- Buttons and tiles take taps over at least 48 × 48 dp.
- Colors only from the system palette, the accent color for a few details.
- Text sizes 11, 12, 14, 16 and 22. Text never shrinks; it wraps or gets more room.
- Material Symbols, filled, and one badge style.
- Checked in every size from 1 × 1 to 4 × 4, light and dark.
