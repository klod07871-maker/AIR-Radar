# OralUA

Android-приложение с картой официальных региональных и районных статусов воздушной тревоги Украины.

## Источник данных

- NEPTUN: `https://neptun.in.ua/api/v1/alerts` (REST, без API-ключа).
- Используются только статусы тревог по областям и районам. Данные об отдельных перемещающихся объектах не отображаются.
- NEPTUN — информационный агрегатор, а не официальная система оповещения. Всегда ориентируйтесь на официальные сигналы тревоги.
- На экране приложения есть обязательная ссылка на NEPTUN.

## Сборка

APK автоматически собирается через GitHub Actions: **Actions → Build APK → Artifacts → OralUA-apk**.

Приложение: `app/src/main/assets/index.html` + Android WebView wrapper.


## Official alert notifications

- The app can show Android local notifications when the official regional alert status changes while the app is running.
- Android 13+ asks for notification permission when alert notifications are enabled in Settings.
- This is **not remote push delivery**: the current project has no Firebase Cloud Messaging server or background push service, so notifications are not guaranteed after the app is closed or the OS stops it.
- The map summary shows current oblast and district alert totals from NEPTUN's official-alert endpoint. It does not show live positions or counts of military objects.
