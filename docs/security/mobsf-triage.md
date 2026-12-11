# MobSF scan triage

**Scan:** 2026-12-11, MobSF v4.7.1 (Docker, run locally), static analysis of the release APK
from `feat/secure-coding` (version 0.1.0, unsigned, R8-minified). **Score: 54/100**, 1 high and
13 warnings, no trackers. The full report stays out of the repository (`security-reports/` is
gitignored) because it quotes the Firebase API key from `google-services.json`.

Class names in the report are R8's short names; they were mapped back with
`app/build/outputs/mapping/release/mapping.txt`.

## High

| Finding | Verdict |
| --- | --- |
| Missing code signing certificate | **Expected for this build.** The scanned APK is the unsigned output of `assembleRelease`; signing (upload key plus Play App Signing) is set up in phase 6. Scan the signed bundle again then. |

## Warnings

| Finding | Verdict |
| --- | --- |
| Base config trusts system certificates | **Intended.** The network security config trusts only the system's certificate authorities (not user-added ones) and forbids clear text. Certificate pinning is not used: the card sources are third-party APIs whose certificates change without notice, and pinning them would break the app. |
| Can be installed on Android 8.0 (minSdk 26) | **Partly addressed (2026-12-11):** minSdk raised to 28 (Android 9), which MediaPipe 1.3.0 needs. Android 9 no longer gets security updates either; raising to 29 (Android 10) stays a phase 6 decision. |
| `GenericIdpActivity`, `RecaptchaActivity` exported | **Library, needed.** Firebase Auth declares them to receive the browser redirect of Google and reCAPTCHA sign-in. |
| `RevocationBoundService` exported | **Library, protected.** Google Sign-In's service, guarded by a signature-level permission held only by Google Play services. |
| `ProfileInstallReceiver` exported | **Library, protected.** AndroidX Profile Installer, guarded by `android.permission.DUMP`, which only the system and adb hold. |
| Hardcoded sensitive information | **False positive.** The matches are field and property names such as `password` in the registration form state, and `key` in sort, chart and attribute classes, plus library classes. No credentials are in the code. |
| Insecure random number generator | **Library only.** gRPC load balancers (Firestore) and Kotlin's random fallback; the app's own code doesn't use random numbers for anything secret. |
| Raw SQL queries | **Library only.** Room's and Firestore's SQLite helpers and Google's data transport. The app's queries are Room `@Query` with bound parameters; `NoDynamicSqlTest` fails the build if raw or string-built SQL appears. |
| IP address disclosure | **Library only.** Guava's `InetAddresses` parser. |
| SHA-1 | **Fixed** in the app's own code: the response and image caches named their files with a SHA-1 of the address; they now use SHA-256 (a hash used for file names, not for security, but no reason to keep a weak one). The other matches are ML Kit and Compose internals. |
| MD5 | **Library only.** AppCompat's text helper. |
| Hardcoded secrets | **Expected.** `google_api_key` and `google_crash_reporting_api_key` come from `google-services.json`; Firebase API keys identify the project and are not secret, but they must be restricted to the app's package and signing fingerprints ([firebase-setup.md, section 7](../firebase-setup.md#7-protect-the-project-before-publishing)). The other 600-odd matches are translated "Password"/"Passkey" labels from AndroidX Credentials and symbol names in ML Kit's native libraries. |

## To repeat the scan

```
docker run -d --name mobsf -p 127.0.0.1:8000:8000 -e MOBSF_API_KEY=<random> opensecurity/mobile-security-framework-mobsf:v4.7.1
curl -F file=@app-release.apk -H "Authorization: <key>" http://127.0.0.1:8000/api/v1/upload
```
Then `scan`, `scorecard` and `download_pdf` with the returned hash
([API docs](https://mobsf.github.io/docs/#/rest_api)); stop and remove the container afterwards.
