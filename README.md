# OralUA

Android-приложение с картой официальных региональных и районных статусов воздушной тревоги Украины.

## Источник данных

- Тревоги: alerts.in.ua с личным токеном из настроек апки (хранится только на телефоне), без токена NEPTUN. Только для личного теста: перед раздачей другим нужен прокси (`proxy/worker.js`), этого требуют условия alerts.in.ua.

- NEPTUN: `https://neptun.in.ua/api/v1/alerts` (REST, без API-ключа).
- Статусы тревог по областям и районам (`/api/v1/alerts`) и активные угрозы с координатами и курсом (`/api/v1/threats`).
- Подложка карты: © Esri, © OpenStreetMap contributors.
- NEPTUN — информационный агрегатор, а не официальная система оповещения. Всегда ориентируйтесь на официальные сигналы тревоги.
- На экране приложения есть обязательная ссылка на NEPTUN.

## Сборка

APK автоматически собирается через GitHub Actions: **Actions → Build APK → Artifacts → OralUA-apk**.

Приложение: `app/src/main/assets/index.html` + Android WebView wrapper.


## Added features

- Offline snapshot of the last successfully received regional alert statuses.
- A stale-data warning when the connection is unavailable, with manual refresh when online.
- Last successful update time and a live elapsed-time counter.
- Saved places from the Regions screen and a local history of alert starts / all-clear changes.
- Android home-screen widget showing regional alert status and the last successful update time.

The widget and cached map are informational only. A cached status may be outdated; always follow official alerts and local authorities.
