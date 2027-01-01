## Stack

Spring Boot 4.2.1 on Java 21, built with Maven via the bundled wrapper. Single module, group `kniet`, artifact `capypad`, base package `kniet.capypad`.

## Commands

Always use the wrapper, never a system `mvn`.

Use `.\mvnw.cmd` from PowerShell and `./mvnw` from Git Bash.

- Run the app: `./mvnw spring-boot:test-run` — starts it against an ephemeral Testcontainers Postgres (`TestCapypadApplication`); data is lost when the app stops. The local run binds Postgres to fixed host port 15432 (`jdbc:postgresql://localhost:15432/test`, user and password `test`, set in `LocalContainersConfiguration`); tests keep random ports. It activates the `local` profile and needs the gitignored `src/main/resources/application-local.properties` with `capypad.auth.google-client-ids` (the OAuth client IDs whose Google ID tokens are accepted), `capypad.auth.jwt-secret` (Base64, at least 32 bytes: `openssl rand -base64 32`) and `capypad.access.allowed-emails` — without them startup fails
- Full build and test: `./mvnw clean verify`
- Single test class: `./mvnw test -Dtest=CapypadApplicationTests`
- Format: `./mvnw spotless:apply`
- Static analysis: SpotBugs is bound to `verify`, so the full build runs it. A finding that is wrong goes into `spotbugs-exclude.xml` with the reason. On its own: `./mvnw spotbugs:check`

`clean verify`, single tests and running the app all need a running Docker daemon (Docker Desktop) for the Testcontainers Postgres. Without it the tests fail — they are not skipped.

## Formatting

Spotless with **palantir-java-format** is the source of truth. Do not hand-format against it — run `./mvnw spotless:apply` and let it win.

## Spring Boot 4 starter names

Boot 4 renamed the starters. Adding the Boot 3 names will fail to resolve:

- Use `spring-boot-starter-webmvc`, **not** `spring-boot-starter-web`
- Use `spring-boot-starter-webmvc-test`, **not** `spring-boot-starter-test`

Check the Boot 4 artifact name before adding any new starter to `pom.xml` — several were renamed, not just these. After adding one, run `./mvnw -q dependency:resolve`. If the artifact does not resolve, the name is the Boot 3 one — look it up in the `spring-boot-dependencies` 4.2.1 BOM rather than guessing by analogy.

## pom.xml quirks

The empty `<name/>`, `<description/>`, `<url/>`, `<licenses>`, `<developers>` and `<scm>` elements are deliberate — they block inheritance of those values from the Spring Boot parent POM. Do not "tidy them up" or fill them in.

`.mvn/wrapper/maven-wrapper.jar` is gitignored on purpose (`distributionType=only-script`), so a first build downloads Maven 3.9.16 and needs network access. Stay on Maven 3.9: 3.10 dropped a class IntelliJ needs (`org.apache.maven.project.ProjectUtils`), so the project no longer syncs there. The `Dockerfile` names the same version, with Java 21; Dependabot leaves both alone.

## Version

`<version>` of the project in `pom.xml` is the only version, for the backend, Android and iOS: `X.Y.Z`, never `-SNAPSHOT`, with Y and Z below 100. Bump it in the commit of every release (Z for fixes, Y for features, X for big changes) and nowhere else: Gradle and `app/scripts/version.mjs` read it, the build number is computed (1.2.3 → 10203), and `npm run test:scripts` in `app/` fails when another file gets a version of its own. A push that changes `pom.xml` runs both `app.yml` and `backend.yml`, so it also deploys the backend.

## Persistence and auth

Postgres with Spring Data JPA is the chosen data layer. Spring Data JPA, the Postgres driver, Liquibase and the OAuth2 resource server (`spring-boot-starter-security-oauth2-resource-server`) are in `pom.xml`.

The API is stateless: no session, no cookie, CSRF off. The app signs in with native Google Sign-In and sends the Google ID token to `POST /api/auth/google` (the only public route besides `/actuator/health`); `GoogleIdTokenVerifier` checks it against Google's keys and `capypad.auth.google-client-ids`, `AccountProvisioner` applies the allow-list `CAPYPAD_ALLOWED_EMAILS` (`capypad.access.allowed-emails`) and records the login, and `TokenService` issues the app's own HS256 JWT (30 days, key `CAPYPAD_JWT_SECRET`, `sub` = Google `sub`), which every other `/api` call carries as `Authorization: Bearer`. On every request `AccessCheckingJwtConverter` also checks that the subject has a `users` row whose address is still on the allow-list, so removing an address locks its tokens out at once. Login is Google-only. Tests run under the `test` profile (`src/test/resources/application-test.properties`, dummy client ID and key, an unreachable Google key URL so no test touches the network) — every test class that starts the Spring context needs `@ActiveProfiles("test")`.

Two filters of `SecurityConfig` run before the token is checked. `RequestRateFilter` answers 429 with `Retry-After` after 10 logins or 600 other requests a minute from one address (`capypad.rate-limit.*`, practically off in the `test` profile; an IPv6 /64 block counts as one address). The address comes from the `X-Real-IP` header of nginx, trusted only because `compose.yaml` publishes the port on 127.0.0.1 alone: never publish it more widely. An address over the limit is logged by `RateLimitLog` once a minute, at most 20 addresses a minute; a refused login is logged with its address, which goes into the log only through `ClientAddress.forLog`. `Retry-After` is exposed through CORS, and the app waits as long as it says. `RequestSizeFilter` answers 413 to a body over 64 KB, also a chunked one; multipart and form bodies are off in `application.properties`, because they are read around it. A route that needs a larger body or an upload has to change that limit.

Access to a list follows the pair, not per-note membership: a person has at most one partner (`users.partner_id`, stored on both rows, linked in `AccountService` via `PUT/DELETE /api/account/partner`), and a note (`notes.owner_id`, `notes.shared`) is reachable by its owner and, while `shared`, by the owner's partner. The rule lives once in `note/NoteAccess` (JPQL and SQL fragments) and every repository that reads notes or items uses it; anyone else gets 404, the partner gets 403 on deleting. Splitting a pair unshares the notes of both (`PartnersUnlinked` event). Visits are in `note_visits`; every change to an item (add, edit, tick via `PATCH .../items/{itemId}` with `{done}` alone, delete, restore) records `note_changes` via `NoteService.recordChange`, and the change badge of `GET /api/notes` compares the other person's latest change with my visit. `recordChange`, rename and sharing also bump `notes.version` (`Note.name`, `shared` and `version` are written only by the queries of `NoteRepository`, and `User` has `@DynamicUpdate`, so a stale entity never undoes a concurrent change; locks go in one order: `users` by id, `notes`, then the rest, every change of items starts with `NoteService.findForChange`, and sharing locks the owner's row like splitting a pair); `GET /api/notes/{noteId}/items` sends it (with fingerprints of the category order and of the people: who the partner is, names and avatars) as `ETag` and answers `If-None-Match` with 304, which the app's 3 s polling of an open shared list relies on (a list that is not shared is polled too for 30 s after an add left items in Inne, for the AI move; the home screen asks `GET /api/notes` every 5 s) — a new change to a list or its items must bump the version, and anything else the answer starts to hold must go into the fingerprints (`ItemService.versionOf`). There are five note types (`NoteType`), and `namesThings()` splits them: on `SHOPPING` and `PACKING` an item names a thing, so the layers below place it; on `ENTERTAINMENT` (films, series, books, games), `TRAVEL` and `OTHER` (both without categories, all items in `Category.OTHER`) nothing guesses, nothing ever goes to the AI model, and only the same text counts as a repeat ("Matrix 2" is not "Matrix"). There the person picks the category above the field, sent as `category` with an add and a preview; a line then merges only within that category. An image older than 1.1.0 cannot read notes of the three newer types, so once one exists do not roll back past 1.1.0. Categories are the fixed set of the design (`Category`, with hue); their group order is shared by the pair (`category_orders`, written for both, read from the lower user id; `GET/PUT /api/category-orders`, which also send `counts`, the items per category on the lists of the type I can reach, for the Kategorie screen under `/settings/categories`). Categorizing is layered in `CategoryCorrectionService`: first the person's own corrections (`category_corrections`, note type + `CorrectionKey` of the content — the lemmas of its words, so a correction for "Mleko" also covers "Mleka" and "mleko 2 l", but not typos; stored whenever `PATCH .../items/{itemId}` with `content`+`category` actually changes the category: for both people on a shared list, for the author alone on a private one, whose content the partner must not learn; at most 2000 per person, the oldest are forgotten), then the `CategoryAssigner` dictionary (exact and lemma matches first, then typo tolerance from `Typos`: 0/1/2 typos for words of up to 4 / 5–7 / 8+ letters, without diacritics, and only for words Morfologik does not know: a known word such as "paprykarz" matches only exactly) — `ItemService` never calls the assigner directly. Third layer: after an add commits, items that automatic categories left in Inne without a correction go to an AI model, one request per item (`ItemsLeftInOther` event, `ItemAutoCategorizer` with its own pool: 4 requests at once over all lists and a queue of 200, items above that stay in Inne; `AiCallBudget` allows 300 calls per pair and 1000 in total a UTC day, counted in memory, and 100 waiting items per pair; `ChatCompletionsCategoryClassifier` behind `CategoryClassifier`: any OpenAI-compatible `/chat/completions`, used with Cloudflare Workers AI, later possibly a self-hosted Ollama by settings alone); a move happens only if the item is still in Inne, unpicked and unedited, and bumps `notes.version` without a change badge. The prompt numbers the categories with short descriptions (a new `Category` of a type that goes to the model needs one in the classifier) and only the number of one of them is accepted as the answer. Do not add `response_format` with a `json_schema`: measured on 61 items with Llama 3.3 70B it lowered the accuracy from 80% to 57%. The default model, Gemma 4 26B, reached 98% but reasons first, about 5.5 s per item, hence `max_tokens` 1500 and the 30 s timeout. Only the item content and the category names and descriptions go to the provider; any failure leaves the item in Inne and logs just the kind of error. Off without `CAPYPAD_AI_BASE_URL`; tests never call a model (the `test` profile has no base URL; replace `CategoryClassifier` with `@TestBean`, or use `MockRestServiceServer` as `ChatCompletionsCategoryClassifierTests` does). The test profile allow-list holds `alice@`, `carol@`, `dave@` and `allowed@example.com` (the last without an account). Adding (`POST /api/notes/{noteId}/items`, one item per line, serialized per note by a row lock on `notes` so two simultaneous adds of one line merge; the app splits at commas and line breaks and capitalizes) merges a repeated line into the existing item via `DuplicateItemRule` (lemmas compared without Polish letters, so "mydlo" repeats "Mydło"; a ticked one comes back) and answers `{items, added, merged}`; the switches `merge` and `autoCategories` come in the body (the app keeps them in Preferences, on by default). `POST .../items/preview` `{content}` gives the category and duplicate for the hint above the field (in the body, so typed text stays out of proxy logs; the GET is deprecated and stays only for installed apps up to 0.2.2); `POST .../items/restore` `{content, category, done}` is the undo of a swipe delete; `DELETE .../items` clears the whole list, for the owner and the partner alike, and has no undo. Stored data is limited by `capypad.limits.*` (`LimitProperties`): 1000 items per list (add and restore) and 200 lists per owner, counted under a row lock and refused with 409 `ITEM_LIMIT` / `NOTE_LIMIT` and a Polish `detail`, which the app shows while keeping what was typed.

Migrations are additive only: no dropping or renaming columns or tables, because rolling the app back does not roll the schema back. `0001`–`0010` are frozen too: production has run them since 2026-12-26.

Schema is owned by Liquibase alone — `spring.jpa.hibernate.ddl-auto=validate`, so Hibernate never creates or alters tables. Migration conventions:

- The master changelog is `src/main/resources/db/changelog/db.changelog-master.yaml`; it includes everything under `db/changelog/changes/`. Do not add changesets to the master itself.
- Each new migration is a formatted SQL file `db/changelog/changes/NNNN-<slug>.sql`, starting with `--liquibase formatted sql` and declaring `--changeset capypad:NNNN-<slug>`. The four-digit prefix sets the order.
- Never edit a changeset that has already been applied — Liquibase checksums it and startup fails. Fix forward with a new file.

## Secrets

Local secrets belong in `application-local.properties` or `.env`, both already gitignored — never in `src/main/resources/application.properties`, which is committed. In production they live in `/etc/capypad/.env` on the host (template with generation hints: `.env.example`).

- Required: `POSTGRES_PASSWORD`, `CAPYPAD_GOOGLE_CLIENT_IDS`, `CAPYPAD_JWT_SECRET`, `CAPYPAD_ALLOWED_EMAILS`. `deploy/check-env.sh` checks them at the start of every update, before anything on the host changes.
- Optional, but wanted in production (the check only warns): the AI model of the third categorization layer, `CAPYPAD_AI_BASE_URL` (`capypad.categorization.ai-base-url`; without it the layer is off and nothing is sent; for Cloudflare it contains the account ID, so never commit it), `CAPYPAD_AI_API_KEY` (`ai-api-key`; may be blank for a self-hosted model) and `CAPYPAD_AI_MODEL` (`ai-model`, `@cf/google/gemma-4-26b-a4b-it` by default). Locally they go in `application-local.properties`, where `ai-timeout` (30 s) can be set too. Gemini is not used, because its terms require the paid service for apps offered to users in the EEA.
- `compose.yaml` passes each variable by name, so the db container gets only its own password. A new required secret goes into four places in one commit: `compose.yaml`, `REQUIRED_KEYS` in `deploy/check-env.sh`, `.env.example` and this list.

## Conventions

- Markdown docs and commit messages in Polish; code identifiers, comments and Javadoc in English.
- Commit straight to `main` and push right away: no feature branches, no PRs except Dependabot's.
- Every new `@Service`, and every class carrying domain rules (validation, branching, calculation), ships with a test class in the mirrored package under `src/test/java/kniet/capypad/`, named `<ClassName>Tests` after the existing `CapypadApplicationTests`. A commit that adds one without the other is not done.
- Every new controller route needs an entry in `src/test/java/kniet/capypad/config/RouteExamples.java` (a JSON body per variant; a POST that changes nothing uses `readOnly(...)`) — the access sweeps (`AnonymousAccessSweepTests`, `MembershipSweepTests`, `StatelessSweepTests`) enumerate routes from the running context and the consistency test fails on a route without an example. Widening the public set (new `permitAll`, actuator endpoint, second `SecurityFilterChain`) is a deliberate change to `PUBLIC_ROUTES` in `AnonymousAccessSweepTests` in the same commit. For a new route: add the controller method, run `AnonymousAccessSweepTests` (it names the route without an example), add the entry to `RouteExamples`, then run the three sweeps. A `valid` variant has to change the database when a member sends it, an `invalid` one is a real refusal, and the examples assume a note of `RouteExamples.NOTE_TYPE` with one item.
- Tests never fetch Google's keys. A test that needs a signed Google ID token uses `GoogleIdTokens` (test RSA key) and, in a Spring context, replaces `GoogleIdTokenVerifier` with `@TestBean`, as `LoginFlowTests` does.
- Run `./mvnw clean verify` before reporting work done.

## Naming

The domain nouns: a `Note` has a `NoteType` and holds `Item`s, each carrying a `Category`.

- Packages go by feature — `kniet.capypad.note`, `.item`, `.category`, `.notification`, `.access` — with the controller, service, repository and DTOs of a feature sitting together in its package. Cross-cutting configuration goes in `kniet.capypad.config`. Never create `kniet.capypad.controller` or `kniet.capypad.service`.
- JPA entities carry the bare domain noun — `Note`, `Item` — with no `Entity` suffix.
- DTOs are records named `<Noun><Verb>Request` and `<Noun>Response`: `ItemCreateRequest`, `NoteRenameRequest`, `NoteResponse`. Do not use a `Dto` suffix.
- Tables are plural snake_case — `notes`, `items`. This overrides Hibernate's singular default, so every entity needs an explicit `@Table(name = ...)`.
- REST paths are plural and kebab-case under `/api`: `/api/notes/{noteId}/items`.
- Test methods read `shouldDoXWhenY`, in English like every other identifier.

## App

The mobile app lives in `app/`: Angular 22 (standalone, signals, zoneless, Vitest) wrapped in Capacitor 9, with `app/android` and `app/ios` committed. Details and commands: `app/README.md`. Node.js is installed at `C:\Program Files\nodejs`; Git Bash may need it prepended to `PATH`.

- Run every command from `app/`: `npm start`, `npm test -- --watch=false`, `npm run test:scripts` (version, release checks), `npm run lint`, `npm run format` (Prettier is the source of truth, like Spotless for Java), `npm run build`, `npx cap sync android`.
- The backend URL is picked at runtime in `src/environments/environment.ts`: relative under `ng serve` (port 4200, proxied by `proxy.conf.json` to `localhost:8080`), `http://localhost:8080` in a debug build, the public `https://capypad.sigma-kuba.top` in every build that is not debuggable (releases, and `npm run android:production`, a release signed with the debug key for the emulator). A debug build is called "CapyPad dev" and the foot of its settings says "lokalny backend". The debug build needs `adb reverse tcp:8080 tcp:8080` after every emulator start (the WebView silently blocks plain HTTP from `https://localhost` to the private `10.0.2.2`). The mapping is lost whenever the emulator restarts; without it login fails with HTTP status 0 and the generic "Nie udało się zalogować". From PowerShell: `& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" reverse tcp:8080 tcp:8080` (adb is not on `PATH`). Plain HTTP is allowed only by the debug `network_security_config`.
- Login: `AuthService` gets a Google ID token from `@capgo/capacitor-social-login`, trades it at `POST /api/auth/google` and keeps the app token through `storage/session-storage.ts`: Preferences on Android, on iOS the keychain (this device only), with a mark in Preferences because the keychain outlives an uninstall. `authInterceptor` adds the bearer and turns a 401 into a logout. Signing out also ends the Google session, without waiting for the plugin.
- Offline (`src/app/offline/`, details in `app/README.md`): the screens read lists, summaries and category orders from `OfflineStore`, which holds only what the backend answered, for one person (the token's `sub`), and writes it through `storage/data-storage.ts`: Preferences on Android, on iOS files in `Library/NoCloud`, because iOS backs Preferences up. Nothing personal may go straight to Preferences. Rules a change must keep:
  - Every backend answer with a list goes into the store through `ItemsService`/`NotesService`, a change through `OfflineStore.change()`, so a list loaded meanwhile cannot overwrite it. Optimistic rows stay in the screen.
  - A tick always goes through `SyncService.tick()`, never straight to `ItemsService.setDone()`. Screens lay the unsent ticks over the stored list (`withUnsent`). Ticks are sent before anything is loaded, and only a final refusal (4xx other than 408, 425, 429) forgets one.
  - "Offline" is status 0, which `connectionInterceptor` also makes of timeouts, gateway errors and answers that are not the backend's JSON; `navigator.onLine` is only a hint. Any new edit has to be disabled while `ConnectionService.offline()`.
  - Signing out and a 401 erase the store. An answer that arrives after its session ended is dropped by `authInterceptor`.
  - After a change of the stored shape raise `STORE_FORMAT`; the snapshot may be dropped then, but unsent ticks of the previous format should be migrated.
- iOS: bundle ID `net.sunrise600.moonstone8027` (forced by the certificate, iOS only; Android stays `top.sigmakuba.capypad`). `cap sync ios` fails on Windows (EPERM on symlinks), so only the macOS runner syncs. The signing certificate never enters the repo or CI.
- A new Capacitor plugin also goes by hand into `ios/App/CapApp-SPM/Package.swift` and `android.includePlugins` in `capacitor.config.ts` (`npm run test:scripts` checks both). `@capacitor/keyboard` is deliberately iOS only.
- The keyboard of iOS covers the page: `KeyboardService` sets `--keyboard` and `data-keyboard`, and the styles end the screen above it. A bar or sheet at the bottom takes its space from `--bar-bottom`, `--sheet-bottom` or `--safe-bottom`, never straight from `env(safe-area-inset-bottom)`. A button that must keep the keyboard open sits in the field's `form` or under `data-keeps-keyboard`.
- Screens slide with the View Transitions API (`ui/slide.ts`, `styles.scss`), and the depth of the URL gives the direction. A new screen needs the class `screen` on its host, and its URL a segment more than the screen it opens from. The slide starts only after the first picture is drawn (`data-slide-run`); without that a phone loses its beginning. On iOS a finger from either side of the screen steps back (`ui/swipe-back.service.ts`), with a live instance of the screen above under the one that leaves: a new screen also needs its parent in `upOf`, and a horizontal gesture of its own has to leave the sides alone (`onBackEdge`). Android has this gesture in the system.
- What the app says about a type of list (names, "do kupienia", placeholder, whether categories are guessed) lives in `notes/note-types.ts`; a new type needs an entry there.
- Every bottom sheet is `ui/sheet.ts`, which a pull down closes: a vertical gesture of its own inside a sheet has to stop the touch events there.
- The release key of Android comes from the environment or the ignored `app/android/keystore.properties`; without it a release stays unsigned and must never fall back to the debug key.
- CI: `.github/workflows/app.yml` (format, lint, tests, build, then `assembleDebug`; also on `pom.xml`). By hand only: `android-release.yml` (signed APK: the `build` job runs npm and Gradle without secrets, the `sign` job alone gets the key and must never run npm, Gradle or a cache) and `ios.yml` (unsigned IPA). `release.yml` runs after them: once both have passed for one commit of `main`, it makes the GitHub release `vX.Y.Z` with both files, and it leaves a version that already has a tag alone. It is the only workflow that may write to the repo, so it must never run npm, Gradle or a cache. Run lint, tests and build before reporting app work done.
- Actions are pinned to a full commit SHA with the version in a comment. Dependabot (`.github/dependabot.yml`) raises them and the libraries monthly; major versions of libraries by hand. No workflow runs on its pull requests: start `app` or `backend` by hand on the branch before merging.

## Deployment

**The backend has run on the server since 2026-12-26** and is public at `https://capypad.sigma-kuba.top` (Cloudflare, then nginx on the host). Anyone on the internet can call it, so a new public route or a wider limit needs the same care as in "Persistence and auth".

GitHub never reaches the server, the server pulls:

- `.github/workflows/backend.yml` runs on a push to `main` that touches the backend, or manually. `verify` runs `./mvnw clean verify`, then `image` pushes `ghcr.io/kniet/capypad` tagged `latest` and with the full commit SHA, but only while the repository variable `PUBLISH_IMAGE` is `true` (`gh variable set PUBLISH_IMAGE --body true`); without it only the tests run. The `Dockerfile` only packages the jar with a bare `mvn -DskipTests`: `docker build` has no Docker socket for Testcontainers. The repo is public: no self-hosted runner, no `pull_request_target`, no server details (addresses, user or host names) in tracked files.
- On the server `capypad-update.timer` runs `deploy/update.sh` as root every 5 minutes. When the image differs from the running one, it dumps the database, starts the new version and checks `/actuator/health` and `/api/notes`. When the new version fails, the script prints its logs and starts the previous version again.
- After such a return the timer leaves the previous version running, does not try the failed one again and keeps the unit failed until a newer image appears; the journal names both commits. The local image tag points at the previous version too, so a manual `capypad up -d` is safe, but not after `capypad pull` or `capypad down`: before either, pin the good commit from the journal (see Rollback). To retry the failed version, remove `/srv/capypad/failed-image` and run `systemctl start capypad-update`; after a failed first start, run `capypad up -d --wait` instead.
- The return never restores the database, because that could lose newer data: the previous version runs on the newer schema. The dump made just before the update is `/srv/capypad/backups/capypad-<UTC time>-before-<first 12 characters of the failed commit>.sql.gz`.

The GHCR package is public, so the server pulls it without a login and keeps no GitHub token. Nothing secret may ever get into the image.

The image is the only thing the server takes from GitHub. `compose.yaml`, the scripts and the units are installed by hand, also after every change to them, and **before** pushing backend code that needs the change (such as a new variable). As root, with the repo files copied to the current directory:

```bash
install -d /srv/capypad /srv/capypad/bin && install -d -m 700 /srv/capypad/backups /etc/capypad
install -m 644 compose.yaml /srv/capypad/
install -m 755 deploy/*.sh /srv/capypad/bin/
install -m 644 deploy/capypad-update.* /etc/systemd/system/
systemctl daemon-reload && systemctl enable --now capypad-update.timer
```

The public address is `https://capypad.sigma-kuba.top`; nginx on the host proxies it to `127.0.0.1:3010`. The app container has a read-only root filesystem (only `/tmp`, 64 MB, is writable) and no capabilities; the db is only in the `database` network, which has no way out to the internet. Never use a global `docker ... prune` on the host. Every Compose command, `logs` included, needs both files:

```bash
capypad() { docker compose --env-file /etc/capypad/.env -f /srv/capypad/compose.yaml "$@"; }
capypad logs --tail=200 app     # the app
journalctl -u capypad-update    # updates: which commit, when, why it failed
capypad up -d --wait            # apply a changed compose.yaml or .env
```

- **Rollback:** set `CAPYPAD_TAG=<full commit SHA>` in `/etc/capypad/.env` and run `systemctl start capypad-update`. The timer keeps that version until the line is removed; remove it only once a fixed version is published. The database is not rolled back: the older image has to run on the newer schema, which is why migrations are additive only.
- **Backups:** `deploy/pg-dump.sh` writes `capypad-<UTC time>-<label>.sql.gz` and keeps the newest 30 in its directory: `/srv/capypad/backups` before each update, another disk daily from root's crontab (the line is in the script).
- **Restore a dump.** It replaces the whole database, so first run `/srv/capypad/bin/pg-dump.sh --label before-restore`:

```bash
systemctl stop capypad-update.timer
capypad stop app
capypad exec db dropdb -U capypad capypad
capypad exec db createdb -U capypad capypad
gunzip -c <dump>.sql.gz | capypad exec -T db psql -U capypad -d capypad -q -1 -v ON_ERROR_STOP=1 -o /dev/null
capypad up -d --wait
systemctl start capypad-update.timer
```

## Line endings

`.gitattributes` pins `mvnw` to LF and `*.cmd` to CRLF. Leave those alone — normalizing them breaks the wrapper on one platform or the other.
