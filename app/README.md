# CapyPad: aplikacja mobilna

Angular (standalone, signals, zoneless) opakowany w Capacitor. Android i iOS. Backend to Spring Boot z katalogu nadrzędnego, który zwraca tylko JSON pod `/api`.

## Wymagania

- Node.js 26 (`winget install OpenJS.NodeJS.LTS`)
- Android Studio z Android SDK i emulatorem z obrazem **Google Play**, bo bez Google Play nie działa Google Sign-In (`winget install Google.AndroidStudio`, a potem kreator pierwszego uruchomienia)
- Backend uruchomiony lokalnie: `./mvnw spring-boot:test-run` w katalogu nadrzędnym (port 8080)

## Polecenia

Uruchamiane z katalogu `app/`:

| Co                       | Polecenie                                                               |
| ------------------------ | ----------------------------------------------------------------------- |
| Instalacja zależności    | `npm ci`                                                                |
| Przeglądarka             | `npm start`, potem http://localhost:4200 (DevTools w trybie urządzenia) |
| Testy jednostkowe        | `npm test` (Vitest, `-- --watch=false` w CI)                            |
| Lint                     | `npm run lint`                                                          |
| Formatowanie             | `npm run format` (Prettier), sprawdzenie: `npm run format:check`        |
| Build                    | `npm run build` → `dist/app/browser`                                    |
| Kopia buildu do Androida | `npx cap sync android`                                                  |
| Emulator z live reload   | `npx cap run android --live-reload --external`                          |
| Projekt w Android Studio | `npx cap open android`                                                  |
| Emulator z produkcją     | `npm run android:production`                                            |
| Testy skryptów i wersji  | `npm run test:scripts`                                                  |

## Adres backendu

`src/environments/environment.ts` wybiera adres przy starcie apki:

| Build                                         | Backend                           | Po czym poznać                                                                    |
| --------------------------------------------- | --------------------------------- | --------------------------------------------------------------------------------- |
| `ng serve` i live reload                      | adresy względne, proxy na lokalny | stopka Ustawień: „Capypad · lokalny backend” (w emulatorze także numer wersji)    |
| debug (`installDebug`, `npx cap run android`) | `http://localhost:8080`           | nazwa pod ikoną „CapyPad dev”, stopka Ustawień: „Capypad 1.2.3 · lokalny backend” |
| `debugSigned` (`npm run android:production`)  | `https://capypad.sigma-kuba.top`  | nazwa pod ikoną „CapyPad”, stopka Ustawień: „Capypad 1.2.3”                       |
| wydanie: podpisany APK i IPA                  | `https://capypad.sigma-kuba.top`  | jak wyżej                                                                         |

O wyborze decyduje to, czy build natywny jest debugowalny, a nie ustawienie przy budowaniu weba. Wydanie nie jest debugowalne, więc nie może trafić na `localhost`. Dodatkowo build wydania przerywa się, gdy pliki weba mają adres live reload albo nie mają adresu produkcyjnego (`checkWebAssets` w `android/app/build.gradle`, `scripts/check-web.mjs` dla iOS).

**Lokalny backend w emulatorze.** Po każdym starcie emulatora trzeba przekierować port:

```
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" reverse tcp:8080 tcp:8080
```

Adres `10.0.2.2` odpada, bo WebView (Chromium) blokuje z `https://localhost` zapytania HTTP pod adresy prywatne (status 0, bez komunikatu w logu). `http://localhost` przeglądarka uznaje za bezpieczny. Ruch HTTP bez TLS dopuszcza tylko build debug (`android/app/src/debug/res/xml/network_security_config.xml`).

**Produkcja w emulatorze.** `npm run android:production` buduje web, kopiuje go i instaluje w uruchomionym emulatorze build `debugSigned`: taki sam jak wydanie (R8, bez HTTP), ale podpisany kluczem debug, bo jego SHA-1 zna Google. Działa na prawdziwych danych. Zastępuje zainstalowany build debug (i odwrotnie), bo to ta sama apka, a zapisana sesja drugiego backendu kończy się wtedy wylogowaniem.

## Logowanie Google

`@capgo/capacitor-social-login` uruchamia natywny Google Sign-In i zwraca ID token, który `AuthService` wymienia w `POST /api/auth/google` na token apki (JWT na 30 dni). `authInterceptor` dokleja go jako `Authorization: Bearer`, a po 401 wylogowuje i przenosi na `/login`.

Wylogowanie (także po 401 i po wygaśnięciu tokenu) kasuje token i zapisane listy oraz kończy sesję Google (`SocialLogin.logout`), bo inaczej wtyczka na iOS zalogowałaby następną osobę na poprzednie konto bez pytania. Kasowanie danych nie czeka na wtyczkę. Czeka na nią dopiero następne logowanie, najwyżej 3 s, a gdy wtyczka zawiedzie, logowanie wymusza wybór konta (`forcePrompt`). Gdy spóźnione logowanie zastanie w apce inną osobę, jej sesja kończy się, zanim otworzą się dane nowej.

Jednorazowa konfiguracja w Google Cloud Console (APIs & Services → Credentials):

1. **OAuth client ID typu Web application.** Jego ID trafia do `googleWebClientId` w `environment.ts` oraz do `capypad.auth.google-client-ids` w `application-local.properties` backendu. ID token ma audience równe właśnie temu ID: na Androidzie, a na iOS dzięki `iOSServerClientId` (Google SDK wysyła go jako `audience`). Żeby logowanie działało też w przeglądarce pod `ng serve`, dodaj w nim `http://localhost:4200` do „Authorized JavaScript origins”.
2. **OAuth client ID typu Android**: pakiet `top.sigmakuba.capypad` i SHA-1 debug keystore. Do apki ani do backendu nic z niego nie wpisujemy. Google sprawdza po nim tylko, czy podpis apki pasuje. SHA-1 odczytasz poleceniem:
   ```
   keytool -list -v -keystore "%USERPROFILE%\.android\debug.keystore" -alias androiddebugkey -storepass android -keypass android
   ```
   (`keytool` z JBR Android Studio: `C:\Program Files\Android\Android Studio\jbr\bin`). Keystore powstaje przy pierwszym buildzie debug. Klucz wydania ma inny SHA-1 i potrzebuje **drugiego** client ID tego typu, z tym samym pakietem.
3. **OAuth client ID typu iOS**: bundle ID `net.sunrise600.moonstone8027`. Trafia do `googleIosClientId` w `environment.ts`, a odwrócony do `CFBundleURLSchemes` w `ios/App/App/Info.plist`.

Adres e-mail konta musi być na allow-liście backendu (`capypad.access.allowed-emails`), inaczej logowanie kończy się 403.

## Co apka zapisuje w telefonie

Kod jest w `src/app/storage/`. Token i listy nie mogą trafić do kopii zapasowej telefonu:

| Co                                     | Android i przeglądarka   | iOS                                                                                      |
| -------------------------------------- | ------------------------ | ---------------------------------------------------------------------------------------- |
| token (`session-storage.ts`)           | `@capacitor/preferences` | pęk kluczy, `afterFirstUnlockThisDeviceOnly` (`@capgo/capacitor-secure-storage`)         |
| listy i odhaczenia (`data-storage.ts`) | `@capacitor/preferences` | pliki w `Library/NoCloud/capypad`, folderze wyłączonym z kopii (`@capacitor/filesystem`) |
| motyw i ustawienia list                | `@capacitor/preferences` | `@capacitor/preferences`, trafiają do kopii                                              |

Na Androidzie kopie i przenoszenie na nowy telefon wyłączają `allowBackup="false"` i `data_extraction_rules.xml`. Na iOS `Preferences` to `UserDefaults`, a te są w kopii, stąd osobne miejsca.

- **Przejście ze starszej wersji (iOS).** Przy pierwszym starcie token i listy przenoszą się z `Preferences`. Stara kopia znika dopiero, gdy nowa jest zapisana (token jest odczytywany z pęku dla sprawdzenia). Gdy zapis się nie uda, stara kopia zostaje do następnego startu.
- **Pęk kluczy przeżywa odinstalowanie apki.** Dlatego `Preferences` mają znacznik `capypad.session.keychain`: bez niego wpis w pęku jest pozostałością, więc nie loguje, tylko jest kasowany.
- **Pęk odmawia zapisu nowego tokenu.** Token nie trafia nigdzie indziej: sesja trwa do zamknięcia apki.
- **Zapis listy** idzie do pliku obok, a potem zmienia nazwę, więc zamknięcie apki w trakcie nie zostawia połowy pliku.

## Bez internetu

Listy da się oglądać i odhaczać bez sieci, reszta edycji jest wtedy zablokowana. Kod jest w `src/app/offline/`:

- **`OfflineStore`**: ostatni stan z backendu (podsumowania, wszystkie listy z pozycjami, kolejność kategorii) i niewysłane odhaczenia. Ekrany czytają listy stąd, także z siecią. Zapis idzie do telefonu (`data-storage.ts`) pod dwa klucze: `capypad.offline.snapshot` (można pobrać ponownie) i `capypad.offline.unsent` (nie można). Oba mają numer formatu i właściciela (`sub` z tokenu). Zapis uszkodzony, w innym formacie albo innej osoby jest pomijany i nadpisywany, a wylogowanie i 401 kasują oba.
- **`connectionInterceptor` i `ConnectionService`**: o braku połączenia decyduje wynik zapytania, nie `navigator.onLine`. Brak odpowiedzi, 10 s ciszy, 502–504, 520–530 i odpowiedź, która nie jest JSON-em backendu, kończą się statusem 0.
- **`SyncService`**: każde odhaczenie, także z siecią, trafia najpierw do zapisu, a potem jest wysyłane, po jednym. Runda to: wysłanie odhaczeń, `GET /api/notes`, a potem tylko te listy, których wiersz się zmienił. Wszystkie listy (z `If-None-Match`) są pobierane przy starcie, po powrocie sieci, co 5 minut i po zmianie partnera lub awatara, bo każda lista zawiera osoby. Bez sieci runda jest ponawiana co 5 s, gdy apka jest na ekranie.

Co się dzieje z odhaczeniem, którego backend nie przyjął:

| Odpowiedź              | Skutek                                                                               |
| ---------------------- | ------------------------------------------------------------------------------------ |
| brak połączenia        | czeka, następna próba przy następnej rundzie                                         |
| 5xx backendu, 408, 425 | czeka, próby po 5 s, 10 s… najwyżej co 5 minut; pozostałe odhaczenia idą dalej       |
| 429                    | czeka, apka nie pyta o nic do końca `Retry-After` (najwyżej 5 minut; bez niego 15 s) |
| 404                    | znika po cichu, bo pozycji albo listy już nie ma                                     |
| 401                    | koniec sesji, zapis jest kasowany                                                    |
| 400, 403, 413 i inne   | znika, z komunikatem, a pozycja wraca do stanu z backendu                            |

Uprawnienie `ACCESS_NETWORK_STATE` na Androidzie jest po to, żeby WebView wysyłał zdarzenia `online` i `offline`. `SyncService` sprawdza po nich od razu, czy backend odpowiada, zamiast czekać na następną rundę. O stanie dalej decyduje wynik zapytania.

W emulatorze sam tryb samolotowy nie odcina backendu, bo `adb reverse` działa dalej. Trzeba też usunąć przekierowanie (`adb reverse --remove tcp:8080`) i uruchomić apkę ponownie, bo otwarte połączenia zostają.

## Limity

Przekroczenie limitu (pozycji na liście, list na osobę) backend odrzuca kodem 409 z polskim `detail`, który apka pokazuje. Przy dodawaniu znikają wiersze pokazane na zapas, a wpisany tekst wraca do pola, przed tym, co wpisano w międzyczasie. Nazwa nowej listy zostaje w arkuszu. Gdy lista nie ma miejsca na pozycję przywracaną przez „Cofnij”, komunikat ma znowu „Cofnij” dla tych, które jeszcze nie wróciły.

## Wersja

Jedyne miejsce z wersją to `<version>` w `../pom.xml`, w formacie `X.Y.Z` bez `-SNAPSHOT` (`Y` i `Z` poniżej 100). Podbija się ją w commicie każdego wydania: poprawki `Z`, nowe funkcje `Y`, duże zmiany `X`. Android czyta ją w `android/app/build.gradle`, iOS dostaje ją od `scripts/version.mjs` przy budowaniu, a stopka Ustawień pyta o nią system. Numer buildu jest wyliczany: `1.2.3` → `10203`. `0.0.0` w `package.json` i w projekcie Xcode to celowe zaślepki, pilnuje ich `npm run test:scripts`.

## Ikona i ekran startowy

Obrazek to awatar kapibary z designu (`public/avatars/capy.svg`) na swoim pastelu, a tło ekranu startowego to `--bg` motywu Kapibara. Android ma wektory (`ic_launcher_foreground.xml`, `splash_icon.xml` w `res/drawable`, kolory w `values/colors.xml`), iOS pliki PNG w `Assets.xcassets` (ikona 1024 px bez przezroczystości, `Splash` 160 pt). Po zmianie awatara trzeba je przerysować.

## Wydanie na Androida

Bez klucza `assembleRelease` daje niepodpisany APK, którego telefon nie zainstaluje. Nigdy nie podpisuje się kluczem debug. Klucz podaje się przez zmienne środowiskowe albo ignorowany plik `android/keystore.properties`:

| Zmienna                     | W `keystore.properties` | Sekret w GitHubie                         |
| --------------------------- | ----------------------- | ----------------------------------------- |
| `CAPYPAD_KEYSTORE_FILE`     | `storeFile`             | `ANDROID_KEYSTORE_BASE64` (plik w Base64) |
| `CAPYPAD_KEYSTORE_PASSWORD` | `storePassword`         | `ANDROID_KEYSTORE_PASSWORD`               |
| `CAPYPAD_KEY_ALIAS`         | `keyAlias`              | `ANDROID_KEY_ALIAS`                       |

Hasło klucza jest takie samo jak hasło pliku (PKCS12). Klucz tworzy się raz, **poza repo**, i trzyma kopię: bez niego nie da się zaktualizować zainstalowanej apki.

```
keytool -genkeypair -v -keystore capypad-release.jks -alias capypad -keyalg RSA -keysize 4096 -validity 10000
keytool -list -v -keystore capypad-release.jks -alias capypad
```

SHA-1 z drugiego polecenia trafia do client ID typu Android w Google Cloud. Podpisany APK buduje uruchamiany ręcznie workflow `android-release.yml` (artefakt `android-apk`). Pierwszy job buduje niepodpisany APK bez dostępu do klucza (`android-apk-unsigned`), drugi tylko go sprawdza i podpisuje przez `apksigner`, bez npm i Gradle.

## iOS

Projekt jest w `ios/`, z zależnościami przez Swift Package Manager. Bundle ID `net.sunrise600.moonstone8027` narzuca certyfikat, dotyczy on tylko iOS i stoi w projekcie Xcode, a nie w `capacitor.config.ts`.

Na Windowsie `npx cap sync ios` kończy się błędem EPERM na dowiązaniach, więc sync i build robi runner macOS: uruchamiany ręcznie workflow `ios.yml` buduje niepodpisany IPA (artefakt `ios-ipa-unsigned`). Podpis i instalacja są poza CI, a certyfikat nigdy nie trafia do repo ani do sekretów. Nową wtyczkę trzeba więc dopisać ręcznie w `ios/App/CapApp-SPM/Package.swift` i w `includePlugins` w `capacitor.config.ts` (pilnuje tego `npm run test:scripts`).

Czym iOS różni się od Androida:

- **Token i listy** leżą poza `Preferences`, zobacz „Co apka zapisuje w telefonie”.
- **Klawiatura** zasłania na iOS stronę, zamiast ją zmniejszać. `KeyboardService` bierze jej wysokość z `@capacitor/keyboard` i ustawia `--keyboard` oraz `data-keyboard` na `<html>`, a style kończą ekran nad nią. Pasek ze strzałkami i „gotowe” jest ukryty, więc klawiaturę zamyka stuknięcie poza polem. Na Androidzie okno zmniejsza system, dlatego wtyczki tam nie ma.
- **Dolny odstęp** pasków i arkuszy ustalają `--bar-bottom`, `--sheet-bottom` i `--safe-bottom` w `styles.scss`. Nowy pasek na dole ma używać ich, a nie `env(safe-area-inset-bottom)`.
- **Tło poza stroną** (pasek stanu, okolice klawiatury) maluje `BridgeViewController` w `CapacitorView.swift` kolorem z `<meta name="theme-color">`, który ustawia `ThemeService`.

## Przejścia między ekranami

Ekrany przesuwają się jak na iPhonie, na obu platformach: w głąb apki od prawej, z powrotem w prawo, w 450 ms. Ruch rusza dopiero, gdy telefon narysuje pierwszą klatkę, inaczej początek by przepadał i ekran przeskakiwał. Kierunek wynika z głębokości adresu (`src/app/ui/slide.ts`), a ruch opisuje `styles.scss` (View Transitions API). Żeby ruch był płynny, animowany jest tylko `transform`, a to, co ekran wczytuje przy otwarciu, czeka na koniec przesunięcia (`slideInterceptor`). Bez animacji przełączają się: pierwszy ekran, logowanie i wylogowanie, telefon z ograniczonym ruchem i WebView, który tego API nie zna.

Na iPhonie wstecz działa też palcem od lewej albo prawej krawędzi (`src/app/ui/swipe-back.service.ts`): ekran jedzie za palcem, a pod nim widać poprzedni. Na ekranach 120 Hz `CapacitorView.swift` wyłącza w WebKicie wewnętrzne ograniczenie do ok. 60 klatek (prywatne API, przeszkoda dopiero przy App Store). Puszczenie przed 35% szerokości cofa ruch, chyba że był to szybki rzut. Przy otwartym arkuszu gest nie działa. Na Androidzie ten gest daje system.

## CI

- `app.yml` (zmiany w `app/**` i `pom.xml`): format, lint, testy i build weba, potem `cap sync`, `assembleDebug` Androida i sprawdzenie wersji APK.
- `android-release.yml` i `ios.yml`: tylko ręcznie, opisane wyżej.
- `release.yml`: gdy oba przejdą dla tego samego commita na `main`, sam tworzy wydanie `vX.Y.Z` z podpisanym APK i niepodpisanym IPA. Wydanej już wersji nie zmienia, więc nowe wydanie wymaga podbicia wersji w `pom.xml`.
