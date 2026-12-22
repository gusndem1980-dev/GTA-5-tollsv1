# GTA 5 Tools 1.0.0 — integration candidate

One Android application with a new launcher and two internal activities. Existing RPF and radio engines remain separate to avoid changing binary formats. Original editor and radio screens are retained. Firebase configuration matches the new application ID. No Firebase backend validation was performed.

Build: use GitHub Actions > Build GTA 5 Tools APK > Run workflow, or Android Studio with JDK 21, Gradle 9.3.1 and Android SDK 37 as required by the original projects. Run `bash gradlew assembleDebug`. SDK availability and compilation are not verified here. Debug signing uses the standard Android debug key; configure a persistent private release keystore through KEYSTORE_PATH, STORE_PASSWORD and KEY_PASSWORD before release. Never commit passwords or keystores. Keep repository private until Firebase API restrictions are reviewed.

Test before release: launch both activities and return to dashboard; open/extract/rebuild a copy of an RPF; open and export YTD; verify XML/DLC/model functions; preview and convert audio, rebuild a radio archive and test in game. Test large files and Android versions. Existing format limitations and unsafe overwrite paths have not been fixed. No shared RPF engine or shared settings yet. Original project tests may require adjustment for the new launcher. No APK produced in this environment.
