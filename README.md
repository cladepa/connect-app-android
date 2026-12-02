# Connect

Монолитный Android APK для удалённого управления устройством: FRP-туннель, встроенный SOCKS5-прокси и SSH-сервер (sshd-lite) — всё в одном приложении, без Gradle и без root (но с поддержкой root-устройств).

Собран вручную через `aapt2` + `javac` + `dalvik-exchange` (без Android Studio/Gradle) — подробности в [docs/BUILD.md](docs/BUILD.md).

## Возможности

- **FRP-туннель** (frpc v0.54.0) — проброс SSH/SOCKS5/ADB через внешний VDS с frps
- **Встроенный SOCKS5-прокси** (чистая Java, RFC 1928, опциональная авторизация)
- **SSH-сервер** (sshd-lite, Go) с SFTP — автогенерация RSA-ключа при первом запуске
- **⚡ INIT** — самостоятельная выдача `WRITE_SECURE_SETTINGS` (pm grant / su, без ADB с компьютера) и отключение Android 12+ Phantom Process Killer
- **🔌 ADB** — попытка поднять Wireless ADB daemon через `IAdbManager` Binder reflection
- Многоуровневая живучесть в фоне: `PhoneStateListener` (рестарт после звонка), watchdog-поток каждые 10 сек, `AlarmManager` каждые 3 мин, `AccessibilityService`-вотчдог
- Автосоздание конфигов по умолчанию в `/sdcard/Documents/Connect/`

## Установка

Готовые APK — в [releases/](releases/). Последняя версия: **Connect-v22.apk**.

```
1. Установить APK
2. Создать /sdcard/Documents/Connect/frpc.toml (см. frpc.toml.example, создаётся автоматически)
3. START FRP → START SSH
4. ⚡ INIT — выдать WRITE_SECURE_SETTINGS без USB
5. Настройки → Спец. возможности → Connect → ВКЛ
```

Дефолтные SSH-credentials: `connect` / `Myconnect` (порт 8022) — меняются в `sshd.conf`.

## Структура проекта

```
app/src/main/
├── AndroidManifest.xml
├── java/com/connect/app/
│   ├── MainActivity.java          — UI, статус, логи
│   ├── FrpService.java            — frpc/frps + watchdog + PhoneStateListener
│   ├── SshdService.java           — sshd-lite + генерация RSA-ключа (PKCS#1)
│   ├── Socks5Server.java          — чистый Java SOCKS5 сервер
│   ├── ConfigReader.java          — автосоздание дефолтных конфигов
│   ├── SelfInit.java              — выдача WRITE_SECURE_SETTINGS без ADB
│   ├── AdbInitManager.java        — обёртка над SelfInit
│   ├── AdbManager.java            — запуск ADB daemon через Binder
│   ├── WatchdogReceiver.java      — AlarmManager, BOOT_COMPLETED
│   └── ConnectAccessibilityService.java — доп. уровень живучести
├── jniLibs/{arm64-v8a,armeabi-v7a}/
│   ├── libfrpc.so   — frp client v0.54.0 (Go, кросс-компилирован)
│   ├── libfrps.so   — frp server v0.61.1
│   └── libsshd.so   — sshd-lite (форк jpillora/sshd-lite, commit 7f42235)
└── res/
```

## Текущее состояние и ToDo

Подробный и честный статус — что проверено на реальных устройствах, что
работает лишь частично, что выброшено и почему — см. **[STATUS.md](STATUS.md)**.
Это основной документ для тех, кто форкает проект: короткая версия ниже,
полная картина там.

## Известные ограничения / TODO

- ADB Wireless Pairing (SPAKE2+TLS, Android 11+ pairing code) не доведён до конца — протокол разобран (см. историю разработки), но TLS-handshake внутри pairing-пакетов не стабилен. Текущий путь инициализации — через `pm grant`/`su` напрямую.
- `AdbManager.tryEnableViaIAdbManager()` использует скрытые hidden API через reflection — может не работать на части прошивок (особенно MIUI/HyperOS).
- Android 12+ Phantom Process Killer отключается через `WRITE_SECURE_SETTINGS`, но это настройка уровня `Settings.Global` — не проверено на всех версиях HyperOS.

## Лицензия

Личный проект для собственной инфраструктуры. Используй на свой страх и риск — особенно в части автоматической выдачи системных разрешений.
