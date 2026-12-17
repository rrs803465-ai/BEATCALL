# BeatCall

Custom phone app: mp4 wallpaper ring screen, NCS-style circular spectrum, answer/decline buttons that pulse on the song's beat. Replaces your dialer once you accept the default-phone-app prompt.

## Build
Needs an Android SDK (platform 29+ and build-tools) and JDK 17.

    export ANDROID_HOME=/path/to/android-sdk
    ./build.sh            # -> BeatCall.apk  (aapt2 + javac + d8 + apksigner, no Gradle)

or, with Gradle 7.6+:  `gradle assembleRelease`  -> app/build/outputs/apk/release/

On the phone itself, AndroidIDE can open this folder and build it as-is.

## First run
1. Install, open, accept the permissions and the "default phone app" prompt.
2. Settings: choose an mp4 wallpaper and a ring song.
3. Settings > "Preview the call screen" to see and hear it without a real call.
4. If the visuals feel early or late against the audio, move "Beat sync offset".

## Notes
- No mp4 set: a built-in animated aurora plays behind the call screens.
- Ongoing calls keep a notification (timer + End button). Tap it, or the green bar at the top of the app, to get back to the call screen.
- Waking the screen needs notifications and full-screen calls allowed. Settings > "Wake on call" shows the status.
- Contacts and recents come from Android's shared contact store, the same one your old dialer used. Nothing to import.
- Wallpaper plays muted and loops. H.264 mp4 is the safe choice.
- Silent mode: no sound, visuals still run to the song. Volume key silences a ringing call.
- Quick-reply SMS is not implemented (the service is declared only so Android accepts the app as a dialer).
- DSP tests: `javac -d out app/src/main/java/com/lunyx/beatcall/dsp/*.java test/BeatTest.java && java -cp out BeatTest`

## GitHub Actions
Push to GitHub. `.github/workflows/build.yml` runs the DSP tests, builds with Gradle 7.6.4 / JDK 17, and uploads `BeatCall-apk` (Actions tab > the run > Artifacts). The APK is debug-signed, fine for sideloading.
