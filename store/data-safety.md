# Răspunsurile pentru formularele din Google Play

Le completezi în Play Console, la **App content** (Conținutul aplicației). Sunt pregătite din codul aplicației, dar declarația o faci tu, ca dezvoltator. Citește-le înainte să le trimiți. Pentru testarea internă, formularul Data safety nu este cerut.

## Data safety

| Întrebare | Răspuns |
|---|---|
| Does your app collect or share any of the required user data types? | **Yes** |
| Is all of the user data collected by your app encrypted in transit? | **Yes** |
| Account creation | **My app does not allow users to create an account** |
| Do you provide a way for users to request that their data is deleted? | **No** (dezvoltatorul nu are nicio dată; tot ce e pe dispozitiv se șterge odată cu aplicația) |

Bifează numai tipurile de mai jos:

| Tip de date | Collected / Shared | Ephemeral | Optional | Scop | De unde vine |
|---|---|---|---|---|---|
| App activity → **Other user-generated content** | Collected | No | **Optional** | App functionality | Pasajele trimise la vocea Google sau la AI și întrebările tale, numai cu cheia sau contul utilizatorului |
| Audio → **Voice or sound recordings** | Collected | No | **Optional** | App functionality | Notița vocală dată serviciului de vorbire al telefonului ca să fie scrisă |
| App info and performance → **Diagnostics** | Collected | No | Required | Analytics | Google ML Kit |
| Device or other IDs → **Device or other IDs** | Collected | No | Required | Analytics | Google ML Kit (identificatori ai instalării) |

De ce nu bifăm „Shared”: pasajele pleacă la Google, OpenAI sau Anthropic la cererea utilizatorului, iar Google exceptează un asemenea transfer pornit de utilizator. ML Kit declară că nu dă datele mai departe.

Nu se colectează: nume, e-mail, adresă, contacte, locație, date de plată, mesaje, fotografii, calendar, istoric web, aplicații instalate.

## Celelalte formulare

| Formular | Răspuns |
|---|---|
| Privacy policy | adresa publică unde ai pus `privacy.html` |
| Ads | No, my app does not contain ads |
| App access | All functionality is available without special access. Notă: *Natural Google voices and questions with AI are optional and need the user's own key or account. Everything else works without them.* |
| Content rating | Categoria **All other app types**. Violență, sex, limbaj, droguri, jocuri de noroc: **No**. Utilizatorii comunică între ei: **No**. Locația e dată altora: **No**. Cumpărături digitale: **No**. Dacă întreabă de conținut făcut de AI: **Yes**, răspunsuri despre cartea utilizatorului |
| Target audience | **18 and over** (cel mai simplu; nu îi oprește pe alții să instaleze) |
| News app, Health, Government, Financial features | No / None |
| Advertising ID | No |
| Foreground service permissions | **Media playback**: *Keeps reading a book or audiobook aloud while the screen is off or another app is open. The user starts and stops it.* Aici se cere un film scurt: pornești o carte, blochezi ecranul, se aude mai departe, o oprești din notificare |

## Înainte de lansarea publică

- **AI.** Regulile Google cer ca utilizatorul să poată raporta din aplicație un răspuns nepotrivit. Voxify nu are încă asta. Înainte de lansarea publică fie se adaugă raportarea, fie AI rămâne în afara versiunii publice.
- **„Continuă cu ChatGPT”** depinde de aprobarea OpenAI pentru aplicație.

Surse: [Data safety](https://support.google.com/googleplay/android-developer/answer/10787469), [ML Kit](https://developers.google.com/ml-kit/android-data-disclosure), [conținut făcut de AI](https://support.google.com/googleplay/android-developer/answer/13985936), [servicii în prim-plan](https://support.google.com/googleplay/android-developer/answer/13392821).
