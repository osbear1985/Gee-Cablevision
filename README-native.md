# Gee Cablevision Native Android

Native Kotlin/Jetpack Compose app foundation for Android phones and Android TV. Uses Media3 ExoPlayer, Retrofit/Moshi, Room, Coil, Hilt, and EncryptedSharedPreferences.

## Build
Requires JDK 17, Android SDK 35, and Gradle 8.9:
`gradle assembleDebug`

APK output: `app/build/outputs/apk/debug/app-debug.apk`

Run GitHub Actions workflow **Build Gee Cablevision Native APK** to build and download artifact **Gee-Cablevision-Native-APK**.

The repository's existing HTML player and its separate APK workflow are preserved. This native project is independent of that player.
