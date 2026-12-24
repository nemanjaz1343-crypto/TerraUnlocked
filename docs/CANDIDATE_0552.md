# Potpisani kandidat 0.5.52

Status: vlasnik je odobrio push ove grane i CI build 25.12.2026. Javni release nije odobren.

## Zašto CI

Zvanični ključ nije na ovom računaru, a GitHub secret ne može da se pročita nazad. APK potpisan drugim ključem Android ne bi prihvatio preko postojeće instalacije.

## Kako radi

Push na granu `terra-candidate-0552` pokreće samo `candidate-terra-0552.yml`, sa dva posla na odvojenim virtuelnim mašinama:

1. **`build`**, bez pristupa tajnama: proverava da je poslednji release 0.5.51, pokreće unit testove i pravi nepotpisan APK javne konfiguracije.
2. **`sign`**, na novoj mašini, bez Gradle-a i projektnih skripti: proverava SHA-256, paket i verziju nepotpisanog APK-a, pa ga potpisuje. Samo korak za potpisivanje vidi ključ, a fajl sa ključem se odmah briše.
3. Isti posao poredi potpis sa javnim 0.5.51 i šifruje APK. Potpisan APK napušta mašinu samo šifrovan, a artefakti se brišu posle jednog dana.

Token ima samo pravo čitanja, pa workflow ne može da napravi release, tag ili commit. Aplikacija čita samo `/releases/latest`, tako da korisnici neće dobiti ponudu za ažuriranje.

Privatni ključ za dešifrovanje: `%USERPROFILE%\.terra-dev\candidate-0552\recipient.key`. Ne ide u repo. Ako se izgubi, napravi se nov par i build ponovi.

## Šta postaje javno

Repo je javan, pa push objavljuje **izvorni kod i dokumentaciju** sa grane kandidata, ime grane i dnevnik builda. Nepotpisan APK je jedan dan dostupan kao artefakt; Android ga ne može instalirati. Potpisan APK i ključ ne postaju javni.

## Preuzimanje

```powershell
gh run download <RUN_ID> -n terra-0552-candidate-encrypted -D "$env:USERPROFILE\.terra-dev\candidate-0552\in"
```

Zatim dešifrovanje (`openssl cms -decrypt`), poređenje SHA-256, provera potpisa i instalacija preko zvaničnog 0.5.51 na emulatoru.

## Test na telefonu

1. U postojećoj verziji: DATA → EXPORT BACKUP ZIP, i ZIP sačuvati van telefona. Zabeležiti verziju i nekoliko poznatih beležaka, mesta i otkrivenih oblasti.
2. Zaustaviti praćenje i instalirati APK **preko** postojeće aplikacije. Ako Android prijavi sukob potpisa, stati. **Ne deinstalirati.**
3. Proveriti verziju 0.5.52, maglu, dnevnik, fotografije, putanje, posećena mesta i plan.
4. Napraviti novu kopiju. Očekivana poruka: `BACKUP / EXPORTED AND VERIFIED`.
5. Pokrenuti praćenje, prošetati, zatvoriti i ponovo otvoriti aplikaciju. Nove tačke moraju ostati.
6. Šetnja od 60 minuta sa ugašenim ekranom, uz zabeleženu bateriju pre i posle.

Povratak na 0.5.51 nije moguć bez brisanja aplikacije, zato je kopija iz prvog koraka obavezna.
