# Voxify

A personal library for Android: add your own books, read them, or have them read to you like an audiobook. Reading and listening share one position, so you can stop reading at home and continue listening in the car.

The interface is in Romanian and English: the same as the phone, or chosen in Settings. Books can be in Romanian or English.

## What it does

- **Library**: imports EPUB, PDF, DOCX and TXT files, with covers, authors, progress, favorites, collections and search inside a book. The search of the library also looks through the text of all books and notes. The title and author of a PDF are read from its first pages when the file does not tell them, and books by one author stand together however the name is written.
- **Pages of paper**: photographed with the scanner of Google Play services, they become a book with recognised text.
- **Audiobooks**: imports MP3, M4B, M4A and other recordings. Files of one album become one book; chapter marks inside a file are read. They can be made louder, and long silences shortened.
- **Clean text**: page numbers, running headers, footnotes, contents, imprint and bibliography are recognised and not read aloud. Every skipped passage is listed in the app and can be put back.
- **Listening**: natural Google voices (Chirp 3 HD), Liana HD and Kokoro HD, free neural voices for Romanian and English that work without internet, or the phone's own voice; all can be compared on a passage of the book. There are your own pronunciations for names, chapters, a speed for each book, skips of 10, 15 or 30 seconds, a sleep timer that can be extended and helps to find the place again, lock screen and headset controls, and a car mode with only big buttons. After a pause the voice starts a little earlier, and after a jump there is a way back. Chapters can be recorded in advance for use without internet.
- **Reading**: scrolled or in pages that are turned, two at a time on wide screens; fonts, sizes and paper colours. The original pages of a PDF open one at a time, turned with a swipe or a touch at the edge, or as one long roll; they can be shown on white, sepia or dark paper and without their white margins, with the sentence being spoken marked on them. Mistakes in the text can be corrected.
- **Highlights and notes**: any words, chosen with a finger or drawn over with a pen, as marker, underline or strikethrough, in six colours that can be named, with notes and tags. The same highlight shows in the text and on the PDF page. A copied quote carries its author, title and printed page. Export to Word, Markdown, or a copy of the PDF with everything on it.
- **Handwriting**: pen, pencil and marker that feel the pressure, erasers for whole strokes or parts, straightened shapes, a ruler, lasso, pictures and typed text, on PDF pages and in notebooks with blank, lined, squared or dotted sheets. The pen writes while the hand rests and a finger moves the page. Clippings from a book keep the way back to their place, and strokes remember what the voice was reading. Handwriting can be searched and turned into text on the device, after one download.
- **Words and articles**: a selected word or passage is translated on the phone, or looked up in dexonline or Wiktionary. A web page shared to Voxify becomes a book.
- **Bible**: a PDF of the Bible you own is recognised when it is added. Chapters are chosen by book, chapter and verse, and references in every other book open their verses. No Bible text comes with the app.
- **Spoken notes**: say a thought while listening. The recording stays on the phone; its text is written by the phone's speech service (Android 13 or newer).
- **Questions with your own AI**: summaries of chapters, passages explained and questions about the book, answered from its text with links to the passages. It uses the reader's ChatGPT plan, their own OpenAI or Claude key, or the Claude app. Only the passages needed for a question are sent, and nothing is sent until an account is chosen.
- **Tablets**: side navigation, and the book beside its notebook.
- **Backup and sync**: notes, notebooks, handwriting, progress and plans saved to a file and brought back, or kept the same on several devices through one file, for example in Google Drive. Books are matched by the content of their file and are not in it.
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

For Google Play, a commit with `[play]` in its message also attaches `voxify-play.aab`; with a service account in the secret `PLAY_ACCOUNT`, each release goes to internal testing by itself. The steps, the store texts and pictures, the privacy policy and the answers for Google's forms are in [`store`](store/PASI.md) (in Romanian). A commit with `[store]` draws the screenshots again.

## The natural voice

The app works at once with the phone's voice. For the natural voice, create a Google Cloud API key with the Text-to-Speech API enabled and enter it in Settings. The key is encrypted on the phone and is not included in backups.

Google bills per character after a free monthly amount ([pricing](https://cloud.google.com/text-to-speech/pricing)). The app counts characters and stops at the monthly limit set in Settings; each passage is recorded once and kept with the book.

## The offline voices

Romanian books are read by Liana HD, English ones by Kokoro HD. Liana HD is [Liana High](https://huggingface.co/eduardem/piper-liana-romanian), a Piper voice for Romanian. Kokoro HD is [Kokoro-82M](https://huggingface.co/hexgrad/Kokoro-82M) with four of its speakers. Their files (115 and 95 MB) are not part of the app: they are downloaded from Hugging Face when the reader asks for them, from one fixed version, checked by SHA-256, and kept in `files/voices` until they are deleted in Settings. An interrupted download goes on from where it stopped. After that nothing is sent or fetched.

- `RomanianSounds` in `core` turns text into the sounds the voice was trained on. Romanian spelling gives nearly everything except the stress, which comes from tables in `core/src/main/resources`; [`tools/pronunciation`](tools/pronunciation/README.md) says how they were made.
- `EnglishSounds` does the same for English, with dictionaries for American and British speech and learned rules for names that are in neither.
- `NeuralVoice` runs the models with ONNX Runtime, sentence by sentence, so the player knows exactly when each one ends. The model is loaded once and leaves memory after five quiet minutes.
- If it cannot read, the phone's voice goes on. The app never changes to a paid voice by itself.

Kokoro is under Apache 2.0 and may be used in any app. **Liana is under CC BY-NC 4.0, for non-commercial use only.** With it, a paid app, a subscription or advertisements need the permission of its author. See [`licenses/Liana.txt`](licenses/Liana.txt).

## AI accounts

The app has no AI key of its own. Keys and tokens are encrypted on the phone and are not included in backups. Signing in with ChatGPT follows OpenAI's [sign-in for open-source and locally hosted apps](https://developers.openai.com/siwc/token-sharing-open-source); before publishing the app to others, check with OpenAI that it may use it. Claude subscriptions cannot be used by other apps, so there Voxify takes an API key or hands the question to the Claude app.

## Structure

- `core`: plain Kotlin with no Android code. Book parsing, text clean-up, what to say and how, and the reading plan. Kept separate so that an iPhone version could reuse it.
- `app`: the Android app. `data` (storage, import), `voice` (Google, offline and phone voices), `ai` (accounts and answers), `player` (playback), `work` (downloads, reminder), `ui` (Compose screens).

Texts of the interface are written as `tr("română", "English")`, so that no language can be left out.

Licences of the fonts, the offline voice and what it runs on are in `licenses`.
