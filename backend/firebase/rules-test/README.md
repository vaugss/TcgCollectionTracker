# Firestore rules tests

Tests of [../firestore.rules](../firestore.rules) against the Firestore emulator. They need
Node.js, Java 11+ and the Firebase CLI (`npm install -g firebase-tools`); the first run downloads
the emulator.

```
cd backend/firebase/rules-test
npm install
npm test
```
