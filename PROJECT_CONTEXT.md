# TERRA: stanje projekta

Ažurirano: 25.12.2026.

## Trenutno stanje

- Poslednja javna verzija: **0.5.51** (`versionCode` 180, tag `v0.5.51`, `8f767f6`).
- U pripremi: **0.5.52** (`versionCode` 181), stabilizacioni release. **Nije objavljen i još nema zvanično potpisan APK.**
- Razvoj: `dev/next`, samo lokalno. Grana za CI kandidata: `terra-candidate-0552`, napravljena direktno od `v0.5.51`. `main` je zastareo i nije osnova.
- Paket: `com.terraunlocked`. Zvanični ključ postoji samo kao GitHub Actions secret.

## Šta donosi 0.5.52

Pet P0 stavki: pouzdana rezervna kopija, oporavak bez zaključavanja aplikacije, trajno čuvanje poseta, otpornost na oštećene zapise i GPS istorija u posebnom fajlu. Spisak za korisnike je u [CHANGELOG.md](CHANGELOG.md).

## Odluke

- Izgled aplikacije se u 0.5.52 ne menja.
- Stara GPS istorija ostaje u podešavanjima kao rezerva, ali se posle nadogradnje ne dopunjuje. Reset je briše.
- P1 ne počinje dok nadogradnja ne prođe na telefonu vlasnika.
- Push, workflow i release traže posebno odobrenje ([AGENTS.md](AGENTS.md)).
- Detaljan audit postoji samo lokalno na `dev/next` i ne sme da uđe u istoriju grane koja se šalje. Zato se `dev/next` nikad ne šalje.
- Repo je javan: potpisan kandidat sme da napusti CI samo šifrovan. Javno se kasnije objavljuje isti APK koji je prošao test na telefonu.

## Testirano (Android 16 emulator)

Na verziji 0.5.52 (181):

- Unit testovi 173/173 i release build javne konfiguracije.
- Nadogradnja 0.5.51 → 0.5.52 probnim ključem: sačuvano 5.001 tačka, beleška sa posetama i prilogom, putanja, sačuvano mesto, plan i oznake posećenosti.
- Koraci predloženog workflow-a izvedeni lokalno probnim ključem: potpisivanje, šifrovanje i dešifrovanje. Sam workflow nije pokretan.
- Android odbija APK sa probnim ključem preko zvaničnog 0.5.51, kako i treba.

Na istom P0 kodu, pre promene broja verzije:

- Sigurnost podataka 17/17, rezervna kopija 6/6, praćenje u pozadini 1/1.

Četiri testa interfejsa padaju isto i na neizmenjenom 0.5.51: jedan u `BuildingHologram`, jedan u `DesignKitReview`, dva u `HologramCard`.

## Nije provereno

- Nadogradnja zvanično potpisanim APK-om, na emulatoru i na telefonu.
- Šetnja od 60 minuta, baterija, GPS u pokretu, telefon bez slobodnog prostora.

## Poznata ograničenja

- Prvi prenos GPS istorije radi na glavnoj niti (oko 1,3 s za 100.000 tačaka u debug verziji na emulatoru).
- Fajlovi zadržani posle neuspelog oporavka ostaju i posle reseta istorije.

## Naredni koraci

1. Odobrenje za CI kandidata: `.github/workflows/candidate-terra-0552.yml`, opis u [CANDIDATE_0552.md](docs/CANDIDATE_0552.md).
2. Provera potpisanog APK-a na emulatoru, preko zvaničnog 0.5.51.
3. Test nadogradnje na telefonu.
4. Odluka o objavi 0.5.52, zatim P1.
