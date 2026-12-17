# Box Breathing (Android)

A small native app with a home screen widget.

- Tap the widget to start. Tap it again to stop.
- A chime rings at every change: breathe in, hold, breathe out, hold. Each phase has its own note, so you can follow it with your eyes closed.
- It keeps going with the screen off and plays through your headphones.
- The headphone play/pause button stops it. Disconnecting the headphones stops it too.
- The widget shows the phase, the seconds left and "Round 3 of 13".
- Default: 6/6/6/6 seconds, 5 minutes (13 full rounds), singing bowl.
- In the app you can change each phase (2 to 12 seconds), the length (2, 5, 10 minutes or no limit, capped at 60), the chime (singing bowl, bell, soft) and the volume.
- No internet, no accounts, no tracking. Needs Android 8.0 or newer.

## Build and install (Android Studio)

1. Install Android Studio (free) on your computer.
2. Unzip this folder and open it: File > Open > the `box-breathing-android` folder. Let it finish syncing (it downloads Gradle and the Android build tools the first time).
3. On your phone: Settings > About phone > tap "Build number" 7 times. Then Settings > System > Developer options > turn on "USB debugging".
4. Connect the phone with a USB cable and allow the prompt on the phone.
5. Press the green Run button. The app opens on your phone.

No cable? Use Build > Build App Bundle(s) / APK(s) > Build APK(s), then send
`app/build/outputs/apk/debug/app-debug.apk` to your phone and open it (allow "Install unknown apps" for the app you open it from).

## Add the widget

Long-press an empty spot on your home screen > Widgets > Box Breathing > drag it out. It is 2x2 and can be resized.

## First run

Android 13 and newer asks to allow notifications. Allow it: the session shows a small notification with a Stop button, and Android needs it to keep the chimes playing with the screen off.

## Notes

- Starting a session pauses any music that is playing (it takes the audio, like a music app would). Phone calls mute the chimes until the call ends.
- Some phones (Xiaomi, Samsung, Huawei) stop background apps hard. If a session stops early with the screen off, set the app's battery use to "Unrestricted" in its app settings.

## Files

- `BreathService.kt`: timing, chimes, headphone button, notification.
- `Chimes.kt`: makes the bowl, bell and soft sounds in code.
- `ChimePlayer.kt`: one audio stream that mixes the chimes.
- `BreathWidget.kt` + `res/layout/widget_breath.xml`: the widget.
- `MainActivity.kt` + `BreathView.kt`: the app screen and the box animation.
