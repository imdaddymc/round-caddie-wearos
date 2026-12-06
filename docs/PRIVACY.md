# Round Caddie privacy policy

_Last updated: 30 November 2026_

Round Caddie is a golf GPS app for Wear OS watches, made by Hussain ("we").

## What the app uses

- **Precise location**, only while the app is open or a round you started is in play. It is used on your watch to measure distances to the green, hazards and your shots, and to find golf courses near you.
- **Your rounds and club distances** (strokes, putts, shot positions and clubs), which are stored on your watch and, if you install the Round Caddie phone app, on your phone.

## What leaves your watch

To find courses and load their maps, the app sends a search area (your approximate position, rounded into a search radius around you) to a public OpenStreetMap Overpass server: overpass-api.de, overpass.private.coffee or maps.mail.ru. These servers receive the request like any website visit, including your IP address. We do not run these servers and do not receive the data.

For plays-like distances, the app also sends the course's location and points along its holes to Open-Meteo (api.open-meteo.com) to look up ground heights and the current wind. That request carries course coordinates, not your own position, plus your IP address as with any web request.

If the Round Caddie phone app is installed, each finished round (course name, scores, shot distances and lies, no map positions) is copied from your watch to your phone over the Wear OS connection between them. It does not go through our servers or the internet.

Nothing else is sent anywhere. There are no accounts, ads, analytics or tracking, and we do not sell or share data.

## Keeping and deleting data

Rounds, cached courses and club distances stay on your watch (and synced rounds on your phone) until you uninstall the app or clear its storage (Settings > Apps > Round Caddie > Storage > Clear storage). Uninstalling deletes everything. A single round can also be deleted in the phone app.

## Children

The app is not directed at children under 13.

## Contact

Questions about this policy: open an issue at https://github.com/imdaddymc/round-caddie-wearos/issues.
