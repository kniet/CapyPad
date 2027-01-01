# CapyPad

Wspólne listy zakupów i pakowania dla dwóch osób. Aplikacja na Androida i iPhone'a, z własnym backendem.

## Co potrafi

- **Pięć typów list**, prywatnych albo wspólnych z partnerem: zakupy, pakowanie, podróże, rozrywka (filmy, seriale, książki, gry) i inne. Trzy ostatnie działają bez słownika i bez AI.
- **Kategorie same się ustawiają**: „mleko” trafia do Nabiału, także z odmianą i literówką. Kolejność kategorii można zmienić, a poprawiona kategoria jest zapamiętywana.
- **Bez powtórek**: dopisane drugi raz „mydlo” łączy się z „Mydło”, a odhaczony produkt wraca na listę.
- **Zmiany drugiej osoby** widać na otwartej liście po kilku sekundach, a na ekranie głównym oznacza je znaczek.
- **Bez internetu** listy da się oglądać i odhaczać, a odhaczenia wysyłają się po powrocie sieci.
- **Usuwanie przesunięciem** z możliwością cofnięcia i trzy ciemne motywy.

## Jak to działa

```
aplikacja (Angular + Capacitor)  ── HTTPS, JSON ──>  backend (Spring Boot)  ──>  Postgres
                                                              │
                                                              └──>  model AI (opcjonalnie)
```

| Część | Technologie | Gdzie |
|---|---|---|
| Aplikacja | Angular 22, Capacitor 9 | `app/` |
| Backend | Java 21, Spring Boot 4, Spring Data JPA, Liquibase | `src/` |
| Baza | Postgres 17 | migracje w `src/main/resources/db/changelog/` |
| Wdrożenie | Docker Compose, skrypty i systemd | `compose.yaml`, `deploy/` |

- **Logowanie** tylko przez Google i tylko dla adresów z listy dozwolonych. Backend sprawdza token Google i wydaje własny, ważny 30 dni.
- **Kategoria produktu** jest ustalana po kolei: wcześniejsze poprawki użytkownika, słownik z odmianą polskich słów (Morfologik), a na końcu model AI. Do modelu trafia tylko treść produktu, a bez niego nierozpoznane produkty zostają w „Inne”.
- **Dostęp do listy** ma właściciel, a do wspólnej także jego partner. Dla każdej innej osoby lista nie istnieje (404).

## Uruchomienie lokalne

Potrzebne: JDK 21, uruchomiony Docker i Node.js 26. Do emulatora także Android Studio.

**1. Klient Google.** Załóż w Google Cloud Console client ID typu Web, opis jest w [`app/README.md`](app/README.md#logowanie-google). Własny client ID wpisz też w `app/src/environments/environment.ts`.

**2. Ustawienia backendu.** Utwórz plik `src/main/resources/application-local.properties` (jest poza gitem):

```properties
capypad.auth.google-client-ids=<client ID typu Web>
capypad.auth.jwt-secret=<wynik: openssl rand -base64 32>
capypad.access.allowed-emails=osoba1@example.com,osoba2@example.com
```

**3. Backend** na porcie 8080, z tymczasową bazą w Dockerze (dane znikają po zatrzymaniu):

```bash
./mvnw spring-boot:test-run
```

W PowerShellu zamiast `./mvnw` używaj `.\mvnw.cmd`.

**4. Aplikacja** w przeglądarce, pod http://localhost:4200:

```bash
cd app
npm ci
npm start
```

Emulator, budowanie na telefony i działanie bez internetu opisuje [`app/README.md`](app/README.md).

## Testy

| Co | Polecenie |
|---|---|
| Backend: testy i analiza SpotBugs (potrzebny Docker) | `./mvnw clean verify` |
| Aplikacja: testy | `npm test -- --watch=false` w `app/` |
| Aplikacja: lint i format | `npm run lint` i `npm run format:check` w `app/` |
| Formatowanie backendu | `./mvnw spotless:apply` |

Te same testy uruchamia GitHub Actions po zmianach na `main`.

## Hosting

Workflow `backend.yml` publikuje obraz w GHCR, a serwer sam sprawdza co 5 minut, czy jest nowszy. Przed aktualizacją robi kopię bazy, a gdy nowa wersja nie działa, wraca do poprzedniej. GitHub nie ma dostępu do serwera.

Zmienne środowiskowe opisuje [`.env.example`](.env.example), a instalację, cofanie wersji i odtwarzanie kopii bazy sekcja „Deployment” w [`CLAUDE.md`](CLAUDE.md#deployment). Własna instancja wymaga zmiany adresu backendu w aplikacji, nazwy obrazu w `compose.yaml` i adresu repo w `deploy/update.sh`.

Port aplikacji ma zostać na `127.0.0.1`, za nginx: limit zapytań ufa adresowi z nagłówka `X-Real-IP`.

## Licencja

[MIT](LICENSE)
