# My compose-cast app

A plain Android app (one `MainActivity`) that shows the screens of your compose-cast server with
the SDK `io.composecast:sdk-android`.

1. Run a server with a home screen. The app opens the screen the server names as home (admin
   panel: "Set as home"; files: `homeScreen` in `brand.json`), or `main` if none, e.g.
   `data/screens/main.json`:
   ```json
   { "id": "main", "title": "Hello", "components": [ { "type": "text", "text": "Hello World", "style": "h1" } ] }
   ```
   (server install: https://github.com/ljarka/compose-cast/blob/main/docs/playbooks/install-server.md).
2. `local.properties` with `sdk.dir=/path/to/Android/sdk`, unless `ANDROID_HOME` is set (or open
   the directory in Android Studio).
3. Emulator: `./gradlew installDebug` (server on the computer's port 8080), or
   `./gradlew installDebug -PserverUrl=http://10.0.2.2:8086` for another port.
4. Make it yours: `applicationId`/`namespace` in `app/build.gradle.kts` (and the package of
   `MainActivity`), `app_name` in `app/src/main/res/values/strings.xml`, the release `SERVER_URL`
   (https). `composecast` in `gradle/libs.versions.toml` = your server's release
   (`serverVersion` at `<your server>/version`).

Then edit the screen on the server: the app shows the change without a new build.
Next steps (native screens, host values and lists, events, dark mode, R8):
https://github.com/ljarka/compose-cast/blob/main/docs/guides/android-sdk.md
