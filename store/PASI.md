# Voxify în Google Play, pas cu pas

Denumirile din Play Console se mai schimbă; caută cuvintele îngroșate.

## Etapa 1: pe telefonul tău și al prietenilor (testare internă)

1. **Contul.** Intră pe [play.google.com/console/signup](https://play.google.com/console/signup), alege cont personal sau de companie, plătește o singură dată 25 USD și confirmă identitatea.
   Contul personal nou are nevoie de 12 testeri timp de 14 zile înainte de lansarea publică. Contul de companie nu, dar cere număr D-U-N-S.
2. **Aplicația.** **Create app**: nume `Voxify`, limba `Romanian`, `App`, `Free`.
3. **Prima versiune.** Descarcă `voxify-play.aab` din [ultima versiune](https://github.com/iosifmoldovan/voxify/releases/latest). În **Testing → Internal testing → Create new release**, urcă fișierul, dar **nu publica încă**.
4. **Cheia ta de semnare.** Acesta este pasul care nu se mai poate repara ușor. În aceeași pagină, la **App integrity**, apasă **Change signing key** și alege varianta cu **Java keystore**. Descarcă de acolo `pepk.jar` și cheia de criptare a Google, apoi rulează comanda afișată, cu fișierul `voxify.jks` din folderul `voxify-signing`:

   ```
   java -jar pepk.jar --keystore=voxify.jks --alias=voxify --output=output.zip --include-cert --rsa-aes-encryption --encryption-key-path=encryption_public_key.pem
   ```

   Parola este în `signing.properties`, în același folder, la `storePassword`. Urci `output.zip` în pagină. Așa, versiunea din Play se instalează peste cea de pe GitHub, fără să pierzi cărțile. Dacă lași cheia făcută de Google, va trebui să dezinstalezi aplicația o dată.
5. **Publică** pentru testeri: **Save → Review → Start rollout to Internal testing**. La note pui textul din `ro-RO/whatsnew.txt`.
6. **Testerii.** În fila **Testers**, faci o listă cu adresele lor de Gmail (și a ta, până la 100), apoi le trimiți linkul de la **Copy link**.

## Etapa 2: actualizări fără mâna ta

1. În [Google Cloud](https://console.cloud.google.com), activează **Google Play Android Developer API** și fă un **Service account**, cu o cheie JSON.
2. În Play Console, la **Users and permissions**, invită adresa lui de e-mail, cu dreptul de a publica în canalele de testare pentru Voxify.
3. În GitHub, la **Settings → Secrets and variables → Actions**, adaugă `PLAY_ACCOUNT` cu tot conținutul fișierului JSON.

De atunci, fiecare schimbare din `main` ajunge singură la testeri. Fișierul JSON nu se trimite nimănui și nu se pune în repo.

## Etapa 3: pagina din magazin

Totul e pregătit în acest folder, la **Grow → Store listing**:

| Câmp | Fișier |
|---|---|
| App name, Short, Full description | `ro-RO/title.txt`, `short.txt`, `full.txt` (la fel în `en-US`) |
| App icon | `graphics/icon.png` |
| Feature graphic | `graphics/ro-RO/feature.png` |
| Phone screenshots | `graphics/ro-RO/phone-1…7` |
| 7-inch și 10-inch tablet | `graphics/ro-RO/tablet-1…4` |
| Categorie | Books & Reference |

Politica de confidențialitate (`privacy.html`) are nevoie de numele dezvoltatorului, de o adresă de e-mail publică și de o adresă web publică. Formularele sunt completate în [data-safety.md](data-safety.md).

## Etapa 4: lansarea publică

- cont personal nou: 12 testeri înscriși 14 zile la rând în **Closed testing**, apoi **Apply for production**
- ce scrie la „Înainte de lansarea publică” din [data-safety.md](data-safety.md)
