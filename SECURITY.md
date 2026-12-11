# Security

## Reporting a problem

Please report security problems privately through GitHub's
[private vulnerability reporting](https://github.com/vaugss/TcgCollectionTracker/security/advisories/new)
rather than in a public issue. Say what you found, how to reproduce it and which app version
you used. You'll get an answer within a week.

## What the app keeps

- **On the phone:** your collections (cards, quantities, condition, language, finish), photos you
  took of your cards, settings, and a cache of card data and images. The database is in the app's
  private storage and is not included in Android's cloud backup (`allowBackup="false"`).
- **With an account (optional):** your profile (name, surname, birth date, country, email) and a
  copy of your collections in Firebase (Firestore), readable and writable only by you, as the
  [security rules](backend/firebase/firestore.rules) enforce. Passwords are handled by Firebase
  Authentication; the app never stores them.
- **Sent to card databases:** the text you search for and what the scanner read from a card,
  over HTTPS. Nothing that identifies you.

## How the app protects it

CodeQL runs on demand only until it supports Kotlin 2.5, which the app uses; it goes back to
every pull request then.

The measures and the limits they enforce are listed in phase 5 of the
[roadmap](docs/ROADMAP.md#5-secure-coding--in-progress).
