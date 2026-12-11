# Setting up Firebase for accounts

The app builds and runs without Firebase. Debug builds then use **test accounts** kept in memory:
they disappear when the app closes, and the sign-in screens say so. Release builds hide the
account icon. When `app/google-services.json` exists, the build switches to Firebase by itself:
Firebase Auth for signing in, and Firestore for the profile and the synced collections.

Firebase's free Spark plan is enough for this. Scan photos are not uploaded: Cloud Storage for
Firebase needs the pay-as-you-go Blaze plan for new projects, so photos stay on the phone that
took them and travel only in backup files.

## 1. Create the project

1. Open <https://console.firebase.google.com> and choose **Create a project**.
2. Name it, for example *TCG Collection Tracker*. Google Analytics isn't needed, so you can turn it off.

## 2. Add the Android app

1. On the project overview, choose **Add app → Android**.
2. **Android package name:** `app.tcgcollectiontracker`. This must be exact.
3. **App nickname:** anything, for example *TCG Collection Tracker*.
4. **Debug signing certificate SHA-1:** paste the SHA-1 of this PC's debug key:

   ```
   DC:8E:FD:F9:1E:C2:99:54:38:C8:5C:36:45:48:F5:3B:4A:9A:C7:53
   ```

   Google sign-in only works for builds signed with a key whose SHA-1 is registered.
5. Choose **Register app**. Skip the download for now: download the file after step 3, so it
   includes Google sign-in.
6. Optional: in **Project settings → Your apps → app.tcgcollectiontracker → Add fingerprint**, also add the
   SHA-256:

   ```
   50:6E:AC:1C:D2:27:A6:BD:A0:E7:61:D3:1A:E1:C6:D4:AC:80:E2:B1:15:B7:FA:8E:A0:85:28:39:ED:42:8D:C6
   ```

Building on another PC uses that PC's debug key. Print its fingerprints with
`.\gradlew.bat :app:signingReport` (the `debug` variant) and add them the same way. A release
signing key, once there is one, needs its fingerprints added too.

## 3. Turn on the sign-in methods

**Build → Authentication → Get started → Sign-in method:**

1. **Email/Password:** enable it and save. Leave *Email link* off.
2. **Google:** enable it, pick the project support email, and save. This also creates the OAuth
   *web client* that the app uses for Google sign-in.

## 4. Create the Firestore database

1. Go to **Build → Firestore Database → Create database**.
2. Pick a location close to the users, for example `eur3 (europe-west)`. It can't be changed later.
3. Start in **production mode**.
4. Open the **Rules** tab, replace the rules with the contents of
   [backend/firebase/firestore.rules](../backend/firebase/firestore.rules), and choose **Publish**.
   They let each user reach only `users/{uid}` and what is under it, and check every write: only
   the fields the app writes, their types and sizes (collection name up to 60 characters, card
   name up to 200, card data up to 64 KB), known games, languages, conditions and finishes, and at
   least 1 copy per card (no upper limit beyond what the app's number type holds). Document ids must look like the app's own (letters, digits, `-`,
   `_`). Publish them again whenever that file changes.

   The rules can't count documents, so the limits of 10 000 different cards per collection and
   200 000 per card game are enforced by the app (every way in: adding, scanning, restoring).

The app stores the profile as the document `users/{uid}`, with these fields: `name`, `surname`,
`birthdate` (`yyyy-MM-dd`), `country` (ISO code such as `BR`), `email`, `createdAt` and `updatedAt`.
The age isn't stored: the app calculates it from the birth date.

## 5. Download google-services.json

1. Go to **Project settings → General → Your apps → app.tcgcollectiontracker → google-services.json**.
2. Save it as `app/google-services.json` in this project, next to `app/build.gradle.kts`.

The file is in `.gitignore`. Don't commit it.

If the file was downloaded before Google was enabled in step 3, download it again: the old one
has no web client, and Google sign-in then reports that it isn't available.

## 6. Build and try it

1. In Android Studio, choose **File → Sync Project with Gradle Files**, then run the app.
2. Open the account icon on the collections screen. The "Test mode" note should be gone.
3. Create an account. In the Firebase console you should then see:
   - the user under **Authentication → Users**;
   - the profile under **Firestore → users → (that user's uid)**.
4. Try **Continue with Google**, **Forgot password?** (the email comes from Firebase; check spam),
   editing the profile, signing out, and deleting the account.
5. With collections on the phone, the app asks after signing in whether to upload them. After
   **Upload**, Firestore shows them under **users → (uid) → collections**, each with its cards in
   **entries**.

## 7. Protect the project (before publishing)

1. **Authentication → Settings → User actions:** turn on **Email enumeration protection**, so
   sign-in and password reset don't reveal whether an email has an account.
2. **Authentication → Settings → Password policy:** require at least 8 characters, as the app does
   (the app also stops at 32).
3. **App Check → Apps → app.tcgcollectiontracker:** register **Play Integrity** (it needs the app's
   SHA-256 signing fingerprints, including Play's app signing key once the app is on Play). For
   debug builds, run the app once, copy the debug token from Logcat (tag
   `DebugAppCheckProvider`) and add it under **Manage debug tokens**. Watch the App Check metrics
   for a few days, then **Enforce** it for Cloud Firestore and Authentication.
4. **Google Cloud console → APIs & Services → Credentials:** restrict the Android API key from
   `google-services.json` to Android apps with the package `app.tcgcollectiontracker` and its
   SHA-1 fingerprints, and to the Firebase APIs it uses.

The rules have tests that run against the Firestore emulator: see
[backend/firebase/rules-test](../backend/firebase/rules-test/README.md).

## How sync stores collections

The rules above already cover sync: everything lives under the user's own document.

- `users/{uid}/collections/{collectionId}`: `name`, `game`, `createdAt`, `updatedAt`, `deleted`
- `users/{uid}/collections/{collectionId}/entries/{entryId}`: one stack of identical copies:
  `printingId`, `language`, `condition`, `finish`, `quantity`, `addedAt`, `cardName`, `cardJson`
  (the card's data), `updatedAt`, `deleted`

Times are milliseconds since 1970. When two phones change the same collection or stack, the later
change wins. Deleting something marks it `deleted` instead of removing the document, so the other
phones learn about it. Deleting the account deletes all of these documents. Prices are not synced:
each phone fetches them.

## Troubleshooting

| What you see | Likely cause |
|---|---|
| Still says "Test mode" | `app/google-services.json` is missing or in the wrong folder. Sync Gradle after adding it. |
| "Google sign-in isn't available on this phone" | The SHA-1 of the key that signed the build isn't registered (step 2), or `google-services.json` was downloaded before Google was enabled (step 5). On the emulator, also check a Google account is signed in. |
| "Something went wrong" on registering, but the user appears under Authentication | The Firestore rules weren't published, or the database wasn't created (step 4). |
| "For your security, sign in again before deleting your account" | Firebase asks for a recent sign-in before deleting an account. Sign out, sign in, and delete again. |
