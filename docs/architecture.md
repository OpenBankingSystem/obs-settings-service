# Архітектура obs-settings-service

## Місце в системі

```text
 obs-backofice-ui ──REST──► obs-backoffice-service ──mTLS gRPC (SettingsAdminService)──┐
    (працівник, MFA)          перевіряє сесію в Auth,                                     │
                              передає EmployeeActor                                       ▼
                                                                          ┌───────────────────────┐
                                                                          │ obs-settings-service  │
 obs-auth-service ─┐                                                      │  PostgreSQL: settings │
 obs-mfa-service  ─┤◄──mTLS gRPC GetSnapshot (poll з known_version)───────┤  outbox ──► Kafka     │
 obs-document-... ─┤◄──Kafka obs.settings.changes.v1 (підказка оновитись)─┤                       │
 obs-payment-...  ─┘                                                      └──────────┬────────────┘
                                                                                     │ obs.audit.events.v1
                                                                                     ▼
                                                                              obs-audit-service
```

Сервіс є єдиним власником значень. Споживачі не ходять у нього на кожен запит, а тримають snapshot у пам'яті (`obs-settings-client`) і обчислюють значення локально. Тому затримка й доступність settings-service не впливають на бізнес-запити.

## Модель

| Поняття | Опис |
| --- | --- |
| `SettingDefinition` | Ключ (`auth.password.min-length`), namespace (перший сегмент), сервіс-власник, тип, критичність, дозволені scope, default, guardrails. Додається лише міграцією |
| `SettingValue` | `BOOLEAN`, `INTEGER`, `STRING`, `STRING_LIST`, `DURATION`, `FEATURE_FLAG` |
| `FeatureFlagRule` | `enabled`, `rollout_percent`, `allowed/denied_client_ids`, `channels` |
| Слот | Пара (key, scope). Має `revision`, яка зростає з кожною зміною, також після RESET |
| `ChangeRequest` | Атомарний набір до 50 змін слотів з причиною. Статуси: `PENDING_APPROVAL` → `APPLIED` / `REJECTED` / `CANCELLED` / `EXPIRED` / `STALE` |
| Версія конфігурації | Глобальний монотонний лічильник; кожен apply дає +1 |

Фічафлаг є звичайним налаштуванням типу `FEATURE_FLAG`, тому для флагів і політик працюють ті самі історія, аудит, погодження та snapshot.

## Шари коду

`app/src/main/java/ua/obs/settings`:

| Пакет | Зміст |
| --- | --- |
| `domain` | Агрегат `ChangeRequest` (усі переходи станів, обчислення записів, доменні події `ChangeEvent`), `ChangeSet` (перевірка набору проти каталогу, ревізії слотів), value objects, `ChangePolicy`, порти. Лише JDK |
| `application` | По одному use case на клас: `ProposeChange`, `ApproveChange`, `RejectChange`, `CancelChange`, `ExpireChanges`. Читання: `SettingsQueries` (бекофіс), `SnapshotQueries` (сервіси). `ChangeOutcomes` зберігає результат переходу й роздає події, `Refusals` аудитує відмови |
| `infrastructure` | Spring Data JPA: entity та `*JpaRepository`, адаптери портів `JpaSettingCatalogue`, `JpaSettingReadModel`, `JpaSettingStore`, `JpaChangeRequests`. Outbox і relay у Kafka. Слухачі подій `OutboxAuditTrail` (AuditEvent v1) і `ConfigurationChangePublisher` |
| `interfaces` | mTLS gRPC (allowlist, мапінг proto, помилки), фонове закриття запитів, health-only HTTP |

Порти розділені за клієнтами (ISP): `SettingCatalogue` (визначення), `SettingReadModel` (читання), `SettingStore` (запис застосованих змін), `ChangeRequestRepository` (запис запитів), `ChangeRequestReadModel` (читання запитів). Entity не виходять за межі `infrastructure.persistence`: адаптери мапають їх на доменні об'єкти, а `ChangeRequest.restore` відхиляє стан, який не міг з'явитися внаслідок жодного переходу.

`ArchitectureTest` перевіряє напрям залежностей і те, що Spring Data, JPA та Hibernate використовуються лише в `infrastructure`.

## Потік зміни

1. **Propose.** `ChangeSet.of` перевіряє наявність визначень, тип, scope і guardrails. `ChangeRequest.propose` перевіряє право на кожну критичність у наборі та ревізії слотів: невідповідність дає `REVISION_MISMATCH`. Ідемпотентність забезпечує `INSERT ... ON CONFLICT DO NOTHING`.
2. **Лише STANDARD.** Під блокуванням `config_state` агрегат обчислює `AppliedChange` (нова версія, ревізії, старі й нові значення), `SettingStore` записує саме це, а слухачі подій кладуть в outbox `ConfigurationChanged` і аудит. Усе відбувається в одній транзакції.
3. **Є SECURITY.** Запит зберігається як `PENDING_APPROVAL` зі строком `expires_at`.
4. **Approve.** Запит блокується (`FOR UPDATE`). Далі перевіряється строк і правило: інший працівник з роллю `SECURITY`/`SUPER_ADMIN`. Під блокуванням версії `ChangeSet.revalidate` повторно перевіряє каталог, а агрегат звіряє ревізії: якщо щось змінилося, запит отримує `STALE` без застосування, інакше виконується apply, як у кроці 2.
5. **Відмови** (`DENIED`/`FAILED`) записуються в аудит окремою транзакцією після rollback.

Повтор approve/reject/cancel тим самим працівником повертає збережений результат, тому після `UNKNOWN` у бекофісі виклик можна безпечно повторити.

## Snapshot і клієнт

`GetSnapshot` читає версію й значення в одній read-only `REPEATABLE READ` транзакції, тож snapshot узгоджений. `known_version` дорівнює поточній, і відповідь коротка (`not_modified`). `known_version = 0` завжди повертає повний snapshot.

`SettingsClient`:
- оновлюється кожні N секунд (рекомендовано 30 с) і за подією з `obs.settings.changes.v1`;
- не приймає старішу версію від репліки, що відстає;
- при недоступності settings-service лишає останній валідний snapshot (fail-static) і логує попередження, а вік видно через `lastRefresh()`;
- до першого успішного завантаження `current()` кидає виняток. Сервіс-споживач не повинен ставати ready раніше за `isLoaded()`, щоб не працювати без політик.

Rollout фічафлагу детермінований: bucket = перші 4 байти SHA-256(`<key>:<clientId>`) mod 100. Збільшення відсотка не вимикає клієнтів, які вже отримали функцію.

## Надійність

- Outbox: доставка at-least-once, порядок у межах (topic, key), `acks=all`, idempotent producer, експоненційний backoff до 60 с.
- Кілька реплік безпечні: apply серіалізується блокуванням рядка, а expiry і relay використовують `SKIP LOCKED`.
- `setting_history` є append-only на рівні тригера. Для повної незмінності обліковий запис застосунку не повинен мати прав на `ALTER`/`DROP`/`DISABLE TRIGGER`; міграції виконує окремий власник схеми.
