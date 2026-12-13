# Walking Simulator

A private walk tracker for Android. It records where you walk, colors in the areas you have explored, and keeps everything on your phone. The internet is only used to load the map.

## Features

- Records your walks with GPS, even with the screen off
- Shows the area you have explored on an OpenStreetMap map
- Tracks how much of a circle around your home you have discovered
- Daily stats: distance, steps, time, new ground
- Calendar to look back at any day
- Pins, destinations (you get alerted when you reach them) and photos placed on the map
- Your data is stored relative to a secret center point instead of real coordinates
- Backup and restore in a single file
- No account, no ads, no tracking, no Google services
- English and French

## Installation

Works on Android 8 or newer.

1. On your phone, download [walksim.apk](walksim.apk) (open the link, then tap the download button).
2. Open the downloaded file.
3. If Android asks, allow your browser or file app to **install unknown apps**, then go back.
4. Tap **Install**. If Play Protect warns you, tap **More details → Install anyway**. It warns because the app is not from the Play Store.
5. Open **Walking Simulator** and pick your center point: a place you will always remember. It works like a password for your data, so write it down somewhere safe. The app offers to copy it before you continue.

### Known issues

- Some phones stop apps running in the background, which pauses tracking. To prevent this, go to **Settings → Apps → Walking Simulator → Battery** and choose **Unrestricted**.

## Build it yourself

1. Install [JDK 17](https://adoptium.net/temurin/releases/?version=17) and [Android Studio](https://developer.android.com/studio).
2. Download this project and unzip it.
3. Open the folder in Android Studio and wait until it finishes loading. This sets up the Android SDK location for you.
4. Open the **Terminal** tab in Android Studio and run:
   - Windows: ```.\gradlew.bat walksimApk```
   - Linux / macOS:```./gradlew walksimApk```
5. Uninstall the previous version from your phone. **This deletes its data**, so make a backup in the app first if you want to keep it.
6. Move `walksim.apk` from the project folder to your phone, open it and install it.

Your build is signed with your computer's debug key, which is why the previous version has to be uninstalled first.

## Credits

- Map data © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), available under the [Open Database License](https://opendatacommons.org/licenses/odbl/)
- Map styles: [OpenStreetMap](https://www.openstreetmap.org), [OpenTopoMap](https://opentopomap.org) (CC-BY-SA) and [CyclOSM](https://www.cyclosm.org) (hosted by OpenStreetMap France)
- Maps displayed with [osmdroid](https://github.com/osmdroid/osmdroid)
- Built by [Claude](https://claude.com)

This project is not representative of my work. This app was originally built just for myself. I'll do my best to fix any issues.

## License

[MIT](LICENSE)
