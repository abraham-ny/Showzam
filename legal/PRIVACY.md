# Showzam privacy policy

Initial draft, not legal advice. Have it reviewed before release.
Developer contact: [TO BE COMPLETED BY THE DEVELOPER]

## No account
The app needs no account, email address or sign-in.

## Stored on your device
Discovery history, favourites, settings, cached film details, any keys you enter, the date of first launch and the number of identification attempts. You can clear history and favourites in the app. Clearing app data or uninstalling removes everything.

## Microphone, files and speech recognition
The microphone is used only after you start listening, and a notification shows while it is on. Android's speech recognition turns audio into text. Depending on your device, it may work on the device or send audio to the speech service's servers. The app does not store recordings or upload them itself. Imported files are decoded to a temporary file that is deleted afterwards.

## What leaves your device
- Lines of dialogue go to Wyzie to identify them, either directly (with your own key) or through the developer's Google Apps Script service.
- Lines of dialogue may also be sent to Yarn (getyarn.io) as a fallback search.
- Title identifiers go to TMDB for details, and images are loaded from TMDB.
- The app downloads configuration from the developer's service and release information from GitHub.
- Requests to the developer's service include a random installation identifier, used for rate limiting.
These services see your IP address and apply their own policies.

## Usage statistics
Off by default. If enabled, the app sends event type (app opened, identified, failed), app version, time, provider or failure reason, and the random installation identifier. Transcripts and recordings are never included. The developer should delete raw rows at least every 90 days.

## Advertising
The first three identification attempts are ad-free. After that, builds with advertising configured use Google Mobile Ads, which may process device identifiers and other data under Google's policies. Where required, you are asked for consent, and you can change it under Ad privacy choices.

## In-app Yarn search
If you open it, you are browsing Yarn's website inside the app. Its cookies, ads and policies apply.

## External links
Trailers, streaming pages, affiliate links and Yarn searches open in other apps or your browser.
