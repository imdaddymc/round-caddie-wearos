# Round Caddie for Wear OS

Golf GPS range finder for Wear OS watches (Pixel Watch, Galaxy Watch 4 and later, and other Wear OS 3+ watches).
It is the Wear OS version of Round Caddie for Pebble Round 2, with extras the bigger screen allows.

## What it does

- **Distances to the green:** front, centre (or the pin, where it's mapped) and back, measured along your line to the flag.
- **Runs on the watch on its own.** It uses the watch's GPS (or the phone's, on watches without one). No phone app needed.
- **Phone companion (optional):** finished rounds sync to the Round Caddie phone app, with round history, a scorecard per round, and strokes-gained trends (off the tee, approach, short game, putting) so you can see where strokes go.
- **Logs the round as a golf workout:** heart rate, calories, steps and distance from the watch, saved to Health Connect by the phone app. Turn it off in Settings > Log as workout.
- **Hole map:** the hole drawn tee to green with fairways, bunkers and water. Tap anywhere for the distance to that spot and from there to the pin. Long-press to clear.
- **Hazards:** reach and carry distances to every bunker and water hazard between you and the green, and which side they are on.
- **Shot tracking:** press **Shot** where you hit from. It counts the stroke, measures the last shot, and shows how far you've walked since.
- **Club distances:** pick the club after each shot. The app learns your average per club and suggests one for the distance.
- **Scorecard:** strokes, putts, penalties, fairways hit (filled in from the map when it can tell) and greens in regulation.
- **Moves to the next hole** by itself when you reach its tee.
- **Always-on screen:** a dimmed distance screen when you drop your wrist, and an ongoing activity on the watch face so one tap gets back to the round.
- Clubs with several courses (an 18 and a 9, North and South) ask which one you are playing. "Nearest green" works on courses without mapped holes.

## Using it

| Screen | What's there |
| --- | --- |
| Distances (first page) | B / centre / F, strokes, shot distance. **Shot**, **Putt** and **Undo** at the bottom. Turn the crown, or tap the arrows at the edges, to change hole. |
| Map (swipe left) | The hole, you, and the pin. Tap for a layup distance. |
| Hazards | Bunkers and water ahead, with reach and carry. |
| More | Scorecard, penalty stroke, fairway hit, club distances, settings, end round. |

The dot by the hole number shows GPS quality: green is within 8 m, amber within 20 m, red worse.

## Where the data comes from

Courses, holes, greens, pins, fairways, bunkers and water come from [OpenStreetMap](https://www.openstreetmap.org) through the free Overpass API.
Coverage varies: if a course has greens but no hole lines, use "Nearest green". Anyone can add or improve a course at openstreetmap.org.
A loaded course is cached on the watch, so later rounds work with weak signal.

## Running well on everyday watches

- Supports Wear OS 3 (API 30) and later, and screens from 192 dp round up.
- GPS asks for a fix every second while you're looking and every 4 s when the screen is dimmed or off.
- The hole map is projected once per hole; a new GPS fix only moves the player dot.
- Black backgrounds throughout, which saves power on OLED screens.
- Course data is parsed off the main thread and cached as compact JSON.

## Building

Needs JDK 17 and the Android SDK (Android Studio sets both up).

```sh
./gradlew :core:test            # course maths, scoring and club stats (no Android SDK needed)
./gradlew :wear:assembleDebug   # watch APK
./gradlew :wear:bundleRelease   # Play Store bundle (.aab)
```

`./gradlew -PcoreOnly :core:test` runs just the maths tests on a machine without the Android SDK.
GitHub Actions runs all of these on every push and keeps the APK, bundle and reports as build artifacts.

To sign the release bundle, put a `keystore.properties` next to this file (never commit it):

```
storeFile=upload.jks
storePassword=...
keyAlias=upload
keyPassword=...
```

or set `RC_KEYSTORE`, `RC_KEYSTORE_PASSWORD`, `RC_KEY_ALIAS` and `RC_KEY_PASSWORD`.

## Publishing

See [docs/PUBLISHING.md](docs/PUBLISHING.md) for the Google Play steps, and [docs/PRIVACY.md](docs/PRIVACY.md) for the privacy policy to host.

## Licences

Map data © OpenStreetMap contributors, under the ODbL. Font: Barlow Semi Condensed, SIL Open Font License (see `wear/FONT-LICENSE.txt`).
