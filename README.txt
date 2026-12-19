TV Home - lightweight Apple TV style launcher (no dependencies, ~50 KB APK)

BUILD (pick one)
A) GitHub (no PC tools needed): create a repo, upload this folder's contents,
   open Actions > "Build APK" > download artifact TVHome-apk (app-debug.apk).
B) Android Studio: open this folder, Build > Build APK(s).
C) Terminal: ./gradlew assembleDebug  -> app/build/outputs/apk/debug/app-debug.apk

INSTALL
adb connect <tv-ip>:5555 && adb install app-debug.apk
(or copy to a USB stick and open with a file manager on the TV)

SET AS DEFAULT
Press Home on the remote and choose "TV Home" > Always.
If the TV doesn't ask: Settings > Apps > Default apps > Home app.
Some Google TV builds block this; then run:
adb shell cmd package set-home-activity com.lite.tvlauncher/.MainActivity

CONTROLS
D-pad to move, OK to open, hold OK for app info / uninstall.
