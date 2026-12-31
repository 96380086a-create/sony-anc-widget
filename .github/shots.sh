#!/bin/bash
# Takes a screenshot of every screen of the app in demo mode (no headphones needed).
set -x
PKG=com.ancwidget.sony
APK=app/build/outputs/apk/release/app-release.apk
mkdir -p shots
adb install -r -g "$APK"
# Roughly the user's phone: 480 px wide, small display size, large font. The screen is extra tall so whole pages fit.
adb shell wm density 213
adb shell settings put system font_scale 1.15
adb shell settings put global window_animation_scale 0
adb shell cmd uimode night no
sleep 2
shot() {
  local name=$1; shift
  adb shell am force-stop $PKG
  adb shell am start -W -n $PKG/.MainActivity --ez demo true --es screen "$name" "$@" >/dev/null
  sleep 3
  adb exec-out screencap -p > "shots/$name.png"
}
for s in home homeAmbient homeSpeech menu eq eqSpeech eqEdit allOpen autoAmbient stc editHome listening room dsee connection \
         sourceSwitch touch touchR ncToggle headGesture autoPause voiceAssist batterySafe caringCharge autoOff selfVoice \
         voiceGuide adaptive activity findEq fitTest devices gestureTest gs widgets widgetsOff about dialog popup confirm offline connecting; do
  shot "$s"
done
# Still frames of the opening animation
for t in 1.3 1.7 2.2 3.4 4.4 5.4 6.7 7.6 8.6; do shot "intro:$t"; done
# The earbuds rising when the app opens: frames with animations switched on
adb shell settings put global animator_duration_scale 1
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --ez demo true --es screen home >/dev/null
for i in 1 2 3 4 5 6 7 8; do adb exec-out screencap -p > "shots/rise_$i.png"; done
adb shell settings put global animator_duration_scale 0
# A dialog (sensitivity chooser) and the overflow menu
adb shell am force-stop $PKG
adb shell am start -W -n $PKG/.MainActivity --ez demo true --es screen home >/dev/null
sleep 3
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
adb pull /sdcard/ui.xml shots/home_ui.xml >/dev/null 2>&1
ls -la shots
