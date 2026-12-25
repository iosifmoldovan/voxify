# Voxify

A personal library for Android: add your own books, read them, or have them read to you like an audiobook. Reading and listening share one position, so you can stop reading at home and continue listening in the car.

The interface is in Romanian. Books can be in Romanian or English.

## What it does

- **Library**: imports EPUB, PDF, DOCX and TXT files, with covers, authors, progress, favorites, collections and search inside a book.
- **Audiobooks**: imports MP3, M4B, M4A and other recordings. Files of one album become one book; chapter marks inside a file are read.
- **Clean text**: page numbers, running headers, footnotes, contents, imprint and bibliography are recognised and not read aloud. Every skipped passage is listed in the app and can be put back.
- **Listening**: natural Google voices (Chirp 3 HD), which can be compared on a passage of the book, or the phone's own voice, own pronunciations for names, chapters, a speed for each book, skips of 10, 15 or 30 seconds, a sleep timer that can be extended and helps to find the place again, lock screen and headset controls. Chapters can be recorded in advance for use without internet.
- **Reading**: fonts, sizes and paper colours, plus the original pages of a PDF, with the sentence being spoken marked on them. Mistakes in the text can be corrected.
- **Notes**: highlights, notes and bookmarks, also while listening, with export.
- **Backup**: notes, progress and plans saved to a file and brought back, matched to books by the content of their file.
- **Reading plan**: by finish date or minutes per day, with a daily reminder.

Books protected by DRM and Kindle files cannot be opened. The text of scanned PDFs, and of scanned pages inside other PDFs, is recognised on the phone after they are added.

## Run it

Requirements: JDK 21 and the Android SDK (platform 37.2). Put the SDK path in `local.properties`:

```properties
sdk.dir=/path/to/Android/Sdk
```

```bash
./gradlew :app:installDebug                    # install on a connected phone or emulator
./gradlew :core:test :app:testDebugUnitTest    # tests, also run on GitHub for every push
./gradlew :app:assembleRelease                 # app/build/outputs/apk/release/app-release.apk
```

The release build is signed with the key described in `signing.properties` (or the file named by the `VOXIFY_SIGNING` environment variable) . Without it the file is `app-release-unsigned.apk`, which phones refuse to install:

```properties
storeFile=/path/to/key.jks
storePassword=...
keyAlias=...
keyPassword=...
```

Keep this key outside the repository and do not lose it: Android only installs an update over the existing app when both are signed with the same key.

## Publish

Every push to `main` that passes the tests is signed and published as a [release](https://github.com/iosifmoldovan/voxify/releases/latest), always downloadable from `releases/latest/download/voxify.apk`. This needs the signing key once:

```bash
./scripts/create-signing-key.sh    # makes the key in ~/voxify-signing and stores it in the GitHub secrets
```

## The natural voice

The app works at once with the phone's voice. For the natural voice, create a Google Cloud API key with the Text-to-Speech API enabled and enter it in Settings. The key is encrypted on the phone and is not included in backups.

Google bills per character after a free monthly amount ([pricing](https://cloud.google.com/text-to-speech/pricing)). The app counts characters and stops at the monthly limit set in Settings; each passage is recorded once and kept with the book.

## Structure

- `core`: plain Kotlin with no Android code. Book parsing, text clean-up, what to say and how, and the reading plan. Kept separate so that an iPhone version could reuse it.
- `app`: the Android app. `data` (storage, import), `voice` (Google and phone voices), `player` (playback), `work` (downloads, reminder), `ui` (Compose screens).

Fonts and their licences are in `licenses`.
