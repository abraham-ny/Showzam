# Setup and release

## 1. Put the code on GitHub
Create a repository and push this folder to `main`. CI builds a debug APK; download it from the run's **Artifacts** section. A public repository is needed for the in-app update check.

## 2. Deploy the backend
1. Create a Google Sheet, then Extensions → Apps Script.
2. Paste `apps-script/Code.gs` and `apps-script/Admin.gs`, add an HTML file named `AdminPanel` with the contents of `AdminPanel.html`; copy `appsscript.json` (enable "Show manifest file" in project settings).
3. Project Settings → Script Properties: `WYZIE_KEY` (from sub.wyzie.io/redeem) and `TMDB_TOKEN` (TMDB API read access token).
4. Run `setup` once and authorise it.
5. Deploy → New deployment → Web app. Execute as **Me**, access **Anyone**.
6. In GitHub: Settings → Secrets and variables → Actions → Variables, add `BACKEND_URL` with the `/exec` URL (optional: it overrides the default in `gradle.properties`). Rebuild.

(With clasp: `clasp login`, `clasp create --type sheets`, `clasp push` from `apps-script/`, run locally, not in CI.)

The endpoint is public, so anyone can spend your daily allowance up to the limits in the Providers tab. Use a free Wyzie key or a capped one, and check Wyzie's terms.

Without a backend, users can enter their own Wyzie key and TMDB token in Settings.

## 3. Signing
Create a keystore once, on any machine with a JDK (a free GitHub Codespace works):

```
keytool -genkeypair -v -keystore release.jks -alias showzam -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 release.jks
```

Add secrets `SIGNING_KEYSTORE_BASE64`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`. Back the keystore up privately: without it you cannot ship updates.

## 4. Ads
Add variables `ADMOB_APP_ID`, `ADMOB_BANNER_ID`, `ADMOB_INTERSTITIAL_ID`, `ADMOB_NATIVE_ID`. Unset means release builds show no ads. Debug builds use Google's test IDs. Check AdMob's rules for apps distributed outside Google Play.

## 5. Release
`git tag v1.0.0 && git push origin v1.0.0` (or on GitHub: Releases → Draft a new release → create the tag). With signing secrets, the workflow publishes a signed APK and its update manifest. Without them it publishes a **debug pre-release** for testing only: it uses a throwaway key (uninstall before installing the next one), shows test ads, and the in-app update check ignores it. To require a minimum version, set the variable `MIN_SUPPORTED_VERSION_CODE`.

## Third-party stores and direct APK
Each store wants a signed APK, an icon, screenshots, a description, a hosted privacy policy URL and a contact email; rules differ, so check each one. Explain the microphone, overlay and notification permissions in the listing. Direct installs require the user to allow installs from their browser or file manager. Keep the same signing key everywhere.

## TMDB licensing
The free API is for non-commercial use. An app whose primary purpose is revenue needs a commercial licence, so contact TMDB before enabling ads or affiliate links.
