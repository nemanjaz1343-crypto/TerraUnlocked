# Lokalni razvoj (Windows)

Osnova: tag `v0.5.51` (`8f767f6`), grana `dev/next`. `main` je na v0.5.42, zastareo je i nije osnova.

## Alati

| Alat | Verzija | Lokacija |
|---|---|---|
| Git / GitHub CLI | 2.56.1 / 2.108.0 | `C:\Program Files\Git`, `C:\Program Files\GitHub CLI` |
| JDK | Temurin 17 (isti major kao CI) | `JAVA_HOME` |
| Gradle | 8.11.1 (isti kao CI) | `%USERPROFILE%\.terra-dev\gradle-8.11.1` |
| Android SDK | platforme 35 i 36, build-tools 35.0.0 | `ANDROID_HOME` |
| Test emulator | AVD `Terra_Test` (Android 16) | `%USERPROFILE%\.android\avd` |

Repo nema `gradlew`, pa se koristi `gradle` iz PATH-a. Ne koristiti Javu 25 iz Android Studija: Gradle 8.11.1 je ne podržava.

## Komande

```powershell
gradle :app:testDebugUnitTest :app:assembleDebug
gradle "-PterraDistribution=play" :app:testDebugUnitTest :app:bundleRelease
emulator -avd Terra_Test -port 5580 -no-snapshot
powershell -ExecutionPolicy Bypass -File scripts\test-upgrade-local.ps1
```

Skripta za nadogradnju gradi v0.5.51 i trenutni kod privremenim lokalnim ključem, upisuje test podatke, instalira novu verziju preko stare i proverava podatke. Radi samo na emulatoru.

## Potpisivanje

- Paket: `com.terraunlocked`
- SHA-256 sertifikata: `60c7da973669479c95a19dfc583fffcd85c527a34ac5c0f8119b7e3f0280b3aa`
- Pravi ključ postoji kao GitHub Actions secret i nije na ovom računaru. Secret se ne može pročitati nazad, pa vlasnik mora imati odvojenu rezervnu kopiju `.jks` fajla i lozinki.
- Lokalni APK je potpisan debug ili test ključem i **ne može** da se instalira preko javne verzije na telefonu. Ne deinstalirati javnu verziju da bi se instalirala lokalna: to briše podatke.

## Šta pokreće CI

| Događaj | Posledica |
|---|---|
| push na `terra-github-update-05NN` | test, potpisan build i **odmah javni release** (za verziju iz workflow-a) |
| push na `main` | test i potpisan kandidat; korak za objavu važi samo za v0.5.42. `publish-terra-0520` do `0523` se pokreću samo ako je izmenjen njihov fajl i staju jer je novija verzija već objavljena |
| push na `terra-candidate-0552` | testovi, pa potpisan i šifrovan kandidat, bez objave |
| push na `terra-private-test-20261219` | potpisan, šifrovan privatni build |
| pull request ka `main` | testovi i Play provera, bez objave |
| ručno `android.yml` sa `publish_stable` na `main` | javni release |
| na svakih 6 sati | `global-events.yml`; može da commit-uje na `main` ako postoji Ticketmaster ključ |

Aplikacija čita `/releases/latest`, poredi verziju iz taga i nudi prvi `.apk`. Svaki release označen kao latest odmah stiže korisnicima.

Za novu verziju: povećati `versionCode` (u kodu 181, javno 180) i `versionName`, i napraviti novi publish workflow sa tačnom prethodnom verzijom i njenim SHA-256.

## Lokalne zaštite od objavljivanja

- `remote.origin.pushurl` je onemogućen, `push.default=nothing`
- `.git/hooks/pre-push` odbija push bez `TERRA_PUSH_APPROVED=yes`; grane i tagovi za objavu traže i `TERRA_PUBLISH_APPROVED=yes`
- `AGENTS.md` traži izričito odobrenje za svaku objavu

Ovo važi samo za ovaj klon. Ne štiti od izmena kroz GitHub sajt, `gh` ili drugi računar.
