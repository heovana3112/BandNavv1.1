# BandNav – Android companion for Huawei Band 6

BandNav is a prototype Android phone app. It calculates a route on the phone, shows the route on an OpenStreetMap view, and posts compact turn-by-turn guidance as Android notifications. Huawei Health can mirror those phone notifications to a paired Huawei Band 6.

## What it does

- Uses the phone's current location as the starting point. The GPS test button checks both GPS and network location providers, then displays coordinates and estimated accuracy.
- Searches a typed destination with OpenStreetMap Nominatim.
- Requests a route from the public OSRM demo routing service.
- Shows the route on the phone using Leaflet and OpenStreetMap tiles.
- Tracks GPS progress and reports the approximate distance to the next maneuver (for example, “rẽ trái sau 350 m”).
- Runs a location foreground service while navigating. One persistent phone notification is updated with the current turn and remaining distance; separate normal notifications are sent for a new maneuver and near-turn alerts (300 m / 100 m) so Huawei Health can mirror key updates.

## Important Band 6 limitation

The Band 6 is not running this APK. The APK is installed on the Android phone. Band 6 receives text notifications that Huawei Health mirrors from the phone; it cannot display this app's live map or a custom navigation screen. Huawei's Petal Maps synchronized-watch navigation list does not include Band 6.

## Important routing limitation

This prototype requests the OSRM `driving` profile. It is a general car route and is **not a motorcycle-aware route for Vietnam**. It may select roads, ramps, or access restrictions unsuitable for motorcycles. It does not automatically recalculate a route after you leave it. Do not rely on this prototype as the sole navigation source; check road signs and local restrictions.

## Build the APK

The build environment used to prepare this project did not contain the Android SDK or Gradle, and outbound access to Google's SDK download host was unavailable. Therefore no compiled APK is included in this package.

To build it on a computer with Android Studio:

1. Install Android Studio and Android SDK Platform 35.
2. Open the `BandNav` folder as an existing Android project.
3. Allow Gradle sync to download Android Gradle Plugin 8.13.2 and its build dependencies.
4. Choose **Build > Build Bundle(s) / APK(s) > Build APK(s)**.
5. The debug APK will be created at `app/build/outputs/apk/debug/app-debug.apk`.

The app has `minSdk 26` (Android 8.0) and uses Java. No Google Maps API key is required.

## Pair with Huawei Band 6

1. Install the generated APK on the Android phone and open BandNav once.
2. Grant location permission. On Android 13 or later, also grant notification permission.
3. Pair the Band 6 with Huawei Health as usual.
4. In Huawei Health, open **Devices > HUAWEI Band 6 > Notifications**.
5. Enable notifications globally and enable **BandNav** in the app list.
6. In Android system settings, allow BandNav notifications and allow Huawei Health notification access. Allow BandNav and Huawei Health to run in the background. On Huawei phones, remove restrictive battery/background launch limits if notifications stop while the screen is off.
7. Keep Bluetooth connected. First tap **Kiểm tra GPS của điện thoại**; confirm that coordinates and accuracy appear. Then enter a destination and tap **Bắt đầu chỉ đường**.

If BandNav is not listed in Huawei Health, first open BandNav and allow its first navigation notification to appear in the phone notification shade, then reopen Huawei Health notification settings. The Band 6 receives mirrored phone alerts; Huawei Health controls which alerts are forwarded. The persistent foreground notification is maintained on the phone, while turn alerts are separately posted for mirroring. Whether an ongoing notification itself is retained as a permanent item on the Band is controlled by Huawei Health/Band firmware and cannot be guaranteed by the APK.

## Data and network use

The app requires an internet connection. The destination query is sent to Nominatim, and the phone's starting GPS coordinates plus destination coordinates are sent to the public OSRM routing service. Map tiles are requested from OpenStreetMap. These are public community services; this prototype does not provide an offline map or a private routing backend.

Map data attribution: © OpenStreetMap contributors. Routing: OSRM demo service. Geocoding: Nominatim.
