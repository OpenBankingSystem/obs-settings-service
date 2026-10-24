# Підключення

## Сервіс-споживач

1. Додайте залежність:

```xml
<dependency><groupId>ua.obs</groupId><artifactId>obs-settings-client</artifactId><version>0.1.0-SNAPSHOT</version></dependency>
```

2. Додайте SPIFFE URI сервісу до `SETTINGS_READERS` у settings-service.

3. Створіть клієнт на mTLS-каналі Spring gRPC і не позначайте сервіс ready, доки snapshot не завантажено:

```java
@Bean(destroyMethod = "close")
SettingsClient settingsClient(GrpcChannelFactory channels) {
    return new SettingsClient(channels.createChannel("settings"), Set.of("auth"),
            Duration.ofSeconds(30), Duration.ofMillis(1500)).start();
}

@Bean HealthIndicator settings(SettingsClient client) {
    return () -> client.isLoaded() ? Health.up().build() : Health.outOfService().build();
}
```

4. Читайте значення в момент використання, а не в конструкторі, щоб зміни підхоплювалися без перезапуску:

```java
var settings = client.current();
int minLength = (int) settings.getLong("auth.password.min-length", EvaluationContext.GLOBAL);
Duration idle = settings.getDuration("auth.session.idle-timeout", EvaluationContext.of(Channel.CHANNEL_MOBILE, null));
List<String> extensions = settings.getList("documents.upload.allowed-extensions", EvaluationContext.of(null, clientId));
boolean instant = settings.isEnabled("payments.instant.enabled", EvaluationContext.of(Channel.CHANNEL_WEB, clientId));
```

5. Щоб зміни застосовувалися швидше, слухайте `obs.settings.changes.v1` власною consumer group і викликайте `client.refresh()`, якщо `version` події більша за `client.current().version()`.

Ключ поза запитаними namespaces або читання з неправильним типом кидає виняток: це помилка коду, а не конфігурації.

## Новий ключ

1. Додайте міграцію `app/src/main/resources/db/migration/V<n>__<опис>.sql` з `INSERT INTO settings.setting_definitions`. Виберіть найвужчі guardrails і критичність: усе, що впливає на автентифікацію, сесії, MFA, файли або ліміти безпеки, має бути `SECURITY`.
2. Default має відповідати поточній поведінці сервісу-власника, тоді розгортання нічого не змінить.
3. Спершу розгорніть settings-service, потім сервіс-власник, який читає ключ.

## Бекофіс

`obs-backoffice-service` викликає `SettingsAdminService` своїм сертифікатом (`spiffe://obs.local/backoffice-service`, додайте його до `SETTINGS_ADMINISTRATORS`) з deadline 1500 ms і заповнює `EmployeeActor` з перевіреного контексту Auth: employeeId, ролі, sessionId та IP кінцевого клієнта. Значення з тіла HTTP-запиту для цього не використовуються.

Пропоновані маршрути `/api/backoffice/v1`:

| Маршрут | RPC |
| --- | --- |
| `GET /settings?namespace=auth` | `ListSettings` |
| `GET /settings/{key}` · `GET /settings/{key}/history` | `GetSetting` · `GetSettingHistory` |
| `POST /settings/changes` з `Idempotency-Key` | `ProposeChange` |
| `GET /settings/changes?status=PENDING_APPROVAL` · `GET /settings/changes/{id}` | `ListChanges` · `GetChange` |
| `POST /settings/changes/{id}/approve` · `/reject` · `/cancel` | `ApproveChange` · `RejectChange` · `CancelChange` |

UI має показувати guardrails із визначення, поточну `revision` слоту (її передають як `expected_revision`), чи потрібне погодження, а для запиту, що чекає, ще автора, причину й строк.
