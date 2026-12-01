# Round Caddie privacy policy

_Last updated: 30 November 2026_

Round Caddie is a golf GPS app for Wear OS watches, made by Hussain ("we").

## What the app uses

- **Precise location**, only while the app is open or a round you started is in play. It is used on your watch to measure distances to the green, hazards and your shots, and to find golf courses near you.
- **Heart rate, steps, calories and distance walked** during a round, only if "Log as workout" is on and you allow body sensors and physical activity. The watch measures these with Wear OS Health Services while the round is in play.
- **Your rounds and club distances** (strokes, putts, shot positions and clubs), which are stored on your watch and, if you install the Round Caddie phone app, on your phone.

## What leaves your watch

To find courses and load their maps, the app sends a search area (your approximate position, rounded into a search radius around you) to a public OpenStreetMap Overpass server: overpass-api.de, overpass.private.coffee or maps.mail.ru. These servers receive the request like any website visit, including your IP address. We do not run these servers and do not receive the data.

For plays-like distances, the app also sends the course's location and points along its holes to Open-Meteo (api.open-meteo.com) to look up ground heights and the current wind. That request carries course coordinates, not your own position, plus your IP address as with any web request.

If the Round Caddie phone app is installed, each finished round (course name, scores, shot distances and lies, no map positions) is copied from your watch to your phone over the Wear OS connection between them. It does not go through our servers or the internet.

If you turn on Health Connect in the phone app, each round that was tracked as a workout is written to Health Connect on your phone as a golf session, with its calories, steps and distance. The app only writes to Health Connect and never reads from it. What you do with that data in Health Connect, and which other apps you let read it, is up to you; you can remove the app's access or its data in Health Connect at any time.

Nothing else is sent anywhere. There are no accounts, ads, analytics or tracking, and we do not sell or share data.

## Keeping and deleting data

Rounds, cached courses and club distances stay on your watch (and synced rounds on your phone) until you uninstall the app or clear its storage (Settings > Apps > Round Caddie > Storage > Clear storage). Uninstalling deletes everything. A single round can also be deleted in the phone app.

## Children

The app is not directed at children under 13.

## Contact

Questions about this policy: open an issue at https://github.com/imdaddymc/round-caddie-wearos/issues.
