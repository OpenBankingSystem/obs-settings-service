# OBS Settings Service

Центральні runtime-налаштування ДБО: фічафлаги, парольна політика, сесії, MFA, дозволені типи файлів, ліміти завантажень, режим технічних робіт та інші параметри сервісів OBS. Адміністратори й менеджери банку змінюють значення через бекофіс, а сервіси читають актуальний snapshot і застосовують його без перезапуску. Java 25, Spring Boot 4.0.11, Spring gRPC 1.0.3, Spring Data JPA (Hibernate 7), PostgreSQL 18, Flyway, Kafka (outbox).

Модулі:

| Модуль | Артефакт | Призначення |
| --- | --- | --- |
| `api` | `ua.obs:obs-settings-api` | proto-контракт `obs/settings/v1/settings.proto` |
| `client` | `ua.obs:obs-settings-client` | бібліотека для сервісів-споживачів: кеш snapshot, резолюція scope, обчислення фічафлагів |
| `app` | `obs-settings-app` | сам сервіс |

[Архітектура та потоки](docs/architecture.md) · [Підключення сервісу-споживача та бекофісу](docs/integration.md)

## Головні правила

- **Каталог ключів живе в коді.** Визначення (`setting_definitions`) додаються лише Flyway-міграцією цього сервісу після code review: ключ існує тоді, коли якийсь сервіс уміє його читати. Працівник змінює значення, але не визначення.
- **Guardrails.** Кожне визначення має тип і межі (`min`/`max`, тривалість, regex, дозволені значення, кількість елементів). Наприклад, мінімальна довжина пароля не може бути меншою за 8, а серед розширень файлів не може з'явитися `exe`. Значення поза межами відхиляються незалежно від ролі.
- **Scope.** Значення задається для `GLOBAL`, `CHANNEL` (WEB/MOBILE/API) або `CLIENT` (UUID компанії), якщо визначення це дозволяє. Найспецифічніший scope має пріоритет: CLIENT → CHANNEL → GLOBAL → default каталогу.
- **Принцип чотирьох очей.** Визначення мають критичність `STANDARD` або `SECURITY`. Набір змін лише зі `STANDARD`-ключами застосовується одразу. Набір, що зачіпає хоч один `SECURITY`-ключ (паролі, сесії, MFA, типи файлів), чекає погодження іншого працівника з роллю `SECURITY` або `SUPER_ADMIN`. Автор не може погодити власну зміну, і це забезпечує також CHECK-обмеження в БД. Непогоджений запит закривається через `SETTINGS_APPROVAL_WINDOW` (типово 72 год).
- **Атомарність і конкуренція.** Зміна (до 50 елементів) застосовується однією транзакцією. Кожен слот (key, scope) має `revision`, і працівник надсилає ту ревізію, яку бачив. Якщо слот змінився до погодження, запит переходить у `STALE` і нічого не застосовується. Усі apply серіалізуються блокуванням версії конфігурації, тож snapshot завжди містить цілі набори змін.
- **Історія та аудит.** `setting_history` є append-only: тригер забороняє UPDATE, DELETE та TRUNCATE. Кожна пропозиція, погодження, відхилення, скасування, закінчення строку й відмова доступу записуються в центральний аудит (`obs.audit.events.v1`) через transactional outbox. В аудит потрапляють лише технічні метадані, без значень і коментарів.
- **Секрети сюди не належать.** Ключі, паролі, токени й сертифікати зберігаються в менеджері секретів, а не в цьому сервісі.

## Ролі

| Дія | Ролі |
| --- | --- |
| Перегляд налаштувань, історії, запитів | `ADMIN`, `MANAGER`, `SUPER_ADMIN`, `REGULATOR`, `SECURITY` |
| Зміна `STANDARD` (фічафлаги, ліміти, повідомлення) | `MANAGER`, `ADMIN`, `SUPER_ADMIN` (застосовується одразу) |
| Пропозиція зміни `SECURITY` | `ADMIN`, `SUPER_ADMIN`, `SECURITY` |
| Погодження/відхилення `SECURITY` | `SECURITY`, `SUPER_ADMIN`, але не автор |
| Скасування власного запиту | автор |

Ролі визначає `obs-backoffice-auth`. Backoffice автентифікує працівника (MFA) і передає `EmployeeActor` (employeeId, ролі, сесію, IP) як атрибуцію. Хто взагалі може викликати API, визначає лише mTLS.

## API

Обидва gRPC-сервіси працюють лише через mTLS і мають окремі allowlist точних SPIFFE URI SAN:

| Сервіс | Allowlist | Хто викликає |
| --- | --- | --- |
| `obs.settings.v1.SettingsAdminService` | `SETTINGS_ADMINISTRATORS` | `obs-backoffice-service` |
| `obs.settings.v1.SettingsQueryService` | `SETTINGS_READERS` | сервіси, що читають налаштування (auth, mfa, document, payment, gateway…) |

Admin: `ListSettings`, `GetSetting`, `GetSettingHistory`, `ProposeChange`, `ApproveChange`, `RejectChange`, `CancelChange`, `GetChange`, `ListChanges`. `ProposeChange` вимагає `Idempotency-Key` (1–128 символів `[A-Za-z0-9._:-]`), прив'язаний до працівника, і причину (наприклад, номер заявки). Повтор із тим самим payload повертає той самий запит, а інший payload з тим самим ключем дає `ABORTED IDEMPOTENCY_KEY_REUSED`.

Query: `GetSnapshot(namespaces, known_version)`. Якщо версія не змінилася, відповідь має `not_modified=true` без даних. Після кожного застосування в `obs.settings.changes.v1` (ключ: namespace) публікується `ConfigurationChanged`. Це лише підказка оновитися, а джерелом правди лишається snapshot.

Помилки мають `google.rpc.ErrorInfo` з domain `obs.settings.v1` і стабільним reason: `VALUE_BELOW_MINIMUM`, `VALUE_NOT_ALLOWED`, `SCOPE_NOT_ALLOWED`, `FOUR_EYES_REQUIRED`, `SECURITY_SETTING_CHANGE_DENIED`, `REVISION_MISMATCH`, `CHANGE_ALREADY_DECIDED` тощо. HTTP віддає лише health probes.

## Початковий каталог

`V2__initial_catalogue.sql`:

| Namespace | Ключі |
| --- | --- |
| `auth` | `password.min-length`, `password.require-{uppercase,lowercase,digit,special}`, `password.history-depth`, `password.max-age`, `login.max-failed-attempts`, `login.lockout-duration`, `session.idle-timeout`, `session.absolute-timeout` (SECURITY) |
| `mfa` | `otp.ttl`, `otp.max-attempts`, `otp.length` (SECURITY) |
| `documents` | `upload.allowed-extensions` (SECURITY, GLOBAL/CLIENT), `upload.max-size-mb`, `upload.max-files-per-request` |
| `payments` | `instant.enabled`, `foreign-currency.enabled` (фічафлаги), `batch-import.max-rows` |
| `cards`, `payroll`, `esign` | `virtual-issue.enabled`, `module.enabled`, `cloud-signature.enabled` (фічафлаги) |
| `platform` | `maintenance.enabled` (флаг з фільтром каналів), `maintenance.message`, `mobile.min-supported-version` |

Новий ключ додається новою міграцією `V<n>__<опис>.sql`. Застарілий ключ не видаляється, а позначається `deprecated=true`: історія на нього посилається, а нові значення він уже не приймає.

## Збірка та перевірка

Для запуску потрібен SunJSSE з `X25519MLKEM768` (перевірено на Temurin 25.0.5.1). [Спільна політика TLS 1.3](../obs-tls/README.md) забороняє класичний обмін ключами. Перед прямим викликом Maven виконайте `mvn -f ../obs-tls/pom.xml install`.

Потрібні Java 25, Maven 3.9+ і Docker (інтеграційний тест піднімає PostgreSQL 18 через Testcontainers):

```bash
./scripts/verify.sh
```

Скрипт встановлює `obs-audit-api` із сусіднього репозиторію й запускає `mvn verify`. Тести перевіряють guardrails, ролі, принцип чотирьох очей, ідемпотентність, `STALE` і закінчення строку, round-trip JSONB, шари (ArchUnit), резолюцію scope та стабільність rollout у клієнті, fail-static поведінку клієнта й повний потік через mTLS gRPC і реальну БД.

Образ збирається з батьківського каталогу `banking`: `docker build -f obs-settings-service/Dockerfile .`.

## Конфігурація

| Змінна | Призначення |
| --- | --- |
| `SETTINGS_DB_URL`, `SETTINGS_DB_USERNAME`, `SETTINGS_DB_PASSWORD` | Власна PostgreSQL; сервіс володіє схемою `settings` |
| `SETTINGS_TLS_CERTIFICATE`, `SETTINGS_TLS_PRIVATE_KEY`, `SETTINGS_TLS_CA` | PEM для mTLS gRPC; перечитуються при оновленні файлів |
| `SETTINGS_ADMINISTRATORS` | SPIFFE URI бекофісу через кому; порожній список забороняє admin API |
| `SETTINGS_READERS` | SPIFFE URI сервісів-споживачів через кому |
| `SETTINGS_GRPC_PORT`, `SETTINGS_HTTP_PORT` | Типово 9098 і 8098 (health) |
| `SETTINGS_KAFKA_BOOTSTRAP_SERVERS`, `SETTINGS_KAFKA_SECURITY_PROTOCOL` | Kafka для outbox. За замовчуванням `SSL` із сертифікатом сервісу; відкритий брокер лише з профілем `dev`, `test` або `local` |
| `SETTINGS_OUTBOX_RELAY_ENABLED` | Публікація outbox; типово true |
| `SETTINGS_APPROVAL_WINDOW` | Строк очікування погодження, ISO-8601, від PT5M до P30D |
| `SETTINGS_EXPIRY_ENABLED` | Фонове закриття прострочених запитів |

Топіки `obs.audit.events.v1` і `obs.settings.changes.v1` мають бути створені заздалегідь, сервіс їх не створює.

## Наступні етапи

Ще не зроблено: REST-маршрути й екран у `obs-backoffice-service`/`obs-backofice-ui`, перехід сервісів-споживачів на `obs-settings-client` (зараз вони мають власні константи), запис у `obs-dev-stack`, заплановане застосування змін (`apply_at`) та експорт історії для регулятора.
