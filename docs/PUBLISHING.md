# Publishing on Google Play

The full, step-by-step guide (checked against Google's docs on 30 November 2026) is here:
https://claude.ai/artifact/Ujhrqsknx4wu6QgtChhByE

This page covers the parts that are specific to this repository.

## 1. Make an upload key (once)

```sh
keytool -genkeypair -v -keystore upload.jks -keyalg RSA -keysize 2048 -validity 10000 -alias upload
```

Keep `upload.jks` and its passwords somewhere safe and out of git. In Play Console, turn on
**Play App Signing** (the default for new apps): Google holds the real signing key, and this
upload key can be reset if it's lost.

## 2. Build the signed bundle

Create `keystore.properties` (see the README), then:

```sh
./gradlew :wear:bundleRelease
```

The bundle is `wear/build/outputs/bundle/release/wear-release.aab`.

## 3. Host the privacy policy

Publish [PRIVACY.md](PRIVACY.md) at a public URL (GitHub Pages, or a Google Site) and paste that
URL into Play Console under **Policy > App content > Privacy policy**. The same link goes in the
store listing.

## 4. Data safety answers

- Data collected: **Location > Precise location**. Purpose: **App functionality**. Not shared, processed on the device, not required to create an account.
- Data sent off the device: an approximate search area to the OpenStreetMap servers, to look up course maps. Declare this as location "collected" for app functionality if you want to be conservative.
- No ads. No account. Data can be deleted by clearing the app's storage.

## 5. Location permission declaration

The app uses location **only in the foreground** (while open, or during a round you started, shown
as an ongoing activity). It never asks for background location, so no background location
declaration or video is needed.

## 6. Screenshots

Play needs at least one square Wear OS screenshot, with no round mask or transparency.
In Android Studio, start a **Wear OS Large Round** emulator, set a location on a golf course in
the emulator's Extended controls > Location, open Round Caddie, and use the emulator's camera button.
Good set: distances, hole map with a layup spot, hazards, scorecard.

## 7. Release on the Wear OS track

Play Console > **Test and release > Advanced settings > Form factors > Add form factor > Wear OS**,
choose the dedicated Wear OS release track, upload the bundle to **Closed testing**, and opt in to
Wear OS review. After 12 testers have been opted in for 14 days, apply for production.

Bump `versionCode` and `versionName` in `wear/build.gradle.kts` for every upload.
