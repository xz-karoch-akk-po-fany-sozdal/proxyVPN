# ProxyVPN

Системный VPN для Android (minSdk 26, targetSdk 34): весь трафик всех приложений уходит через ваш прокси.
Kotlin + Jetpack Compose (Material 3). Без аналитики, телеметрии и рекламы.

**Схема:** `TUN (0.0.0.0/0 и ::/0)` → `hev-socks5-tunnel` (tun2socks, TCP+UDP) → `sing-box` (локальный SOCKS5 на 127.0.0.1, случайный порт и пароль) → ваш прокси (SOCKS5/SOCKS4/HTTP/Shadowsocks/VMess/VLESS/Trojan).

## 1. Как получить APK (без локальной сборки)

1. Создайте на GitHub пустой репозиторий.
2. Распакуйте ZIP и загрузите **содержимое** папки в репозиторий (Add file → Upload files, либо `git push`). Ветка должна называться `main`.
3. Откройте вкладку **Actions** → workflow **Build APK** (запускается сам при push; можно вручную: *Run workflow*).
4. Дождитесь зелёной галочки (≈10–15 минут при первом запуске) → откройте запуск → раздел **Artifacts** → скачайте `proxyvpn-debug-apk`.
5. Для релиза: создайте тег `v1.0.0` — APK прикрепятся к GitHub Release.

`proxyvpn-debug-apk` подписан отладочным ключом и ставится сразу. `proxyvpn-release-apk` без secrets **не подписан** (`app-release-unsigned.apk`) и не установится — ставьте debug или подпишите release (раздел 5).

Для armeabi-v7a: Actions → Run workflow → `abis` = `arm64-v8a,armeabi-v7a`.

## 2. Установка и разрешение VPN

1. Скачайте APK на телефон, разрешите установку из неизвестных источников.
2. При первом нажатии «Подключить» Android покажет системный диалог VPN (`VpnService.prepare()`) — подтвердите. Также разрешите уведомления (Android 13+): без уведомления foreground-сервис VPN не работает.

## 3. Использование

- **Профиль из ссылки:** скопируйте `ss://`, `vmess://`, `vless://`, `trojan://`, `socks5://`, `http://` или `tg://proxy?…` → на главном экране «Импорт из буфера» (или «Профили» → «+» → вставьте ссылку → «Разобрать»).
- **MTProto (Telegram):** профиль типа MTProto не идёт через системный VPN. Выберите его и нажмите «Применить в Telegram» — Telegram откроет диалог включения прокси. Если включён обычный VPN-профиль, Telegram и так работает через него.
- **Split tunneling:** Настройки → включить → выбрать приложения, которые пойдут напрямую. По умолчанию выключено.
- **Экспорт/импорт профилей:** Настройки → JSON (файл содержит пароли открытым текстом).

## 4. Как проверить, что всё идёт через прокси

1. «Проверить соединение» — запрос к `api.ipify.org` через туннель; должен показать IP прокси, не ваш.
2. «Проверить DNS/утечку» — `1.1.1.1/cdn-cgi/trace` через туннель.
3. Кнопки «Открыть ChatGPT / Claude / YouTube» открывают сайты в браузере.
4. Kill switch: во время подключения остановите прокси на сервере — сайты должны перестать открываться (а не открываться с реальным IP).
5. Память: при выключенном VPN `adb shell dumpsys meminfo com.example.proxyvpn` не должен показывать процесс `:vpn`.

**Усиление kill switch:** Android → Настройки → Сеть → VPN → ProxyVPN → «Постоянная VPN» + «Блокировать соединения без VPN». Это единственная гарантия, если систему убьёт сам сервис.

## 5. Подпись release через secrets

Создайте keystore: `keytool -genkeypair -v -keystore release.jks -alias myalias -keyalg RSA -keysize 2048 -validity 10000`

В репозитории: Settings → Secrets and variables → Actions → New repository secret:

| Secret | Значение |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | `base64 -w0 release.jks` |
| `ANDROID_KEYSTORE_PASSWORD` | пароль keystore |
| `ANDROID_KEY_ALIAS` | `myalias` |
| `ANDROID_KEY_PASSWORD` | пароль ключа |

Без secrets всё собирается так же, только release остаётся неподписанным.

## 6. Ограничения и решения

- **MTProto только для Telegram** — это протокол Telegram, в системный VPN не встраивается.
- **QUIC (UDP/443) блокируется** на туннеле (настройка), браузеры откатываются на TCP/HTTP2. WebSocket и HTTP/2 работают штатно.
- **IPv6:** маршрут `::/0` всегда внутри TUN; при выключенной опции IPv6-пакеты отбрасываются (утечки нет).
- **DNS** — только через прокси (запросы перехватываются sing-box и уходят через outbound). Исключение: если сервер прокси задан доменом, его адрес один раз резолвится через 1.1.1.1 *вне* туннеля — используйте IP, чтобы исключить и это.
- **SOCKS4:** без UDP; **Shadowsocks-плагины** (obfs, v2ray-plugin) не поддерживаются — такие ссылки отклоняются.
- UDP через SOCKS5/HTTP-прокси зависит от сервера: HTTP-прокси UDP не поддерживает вовсе.
- Само приложение исключено из VPN (иначе соединение с прокси зациклится), поэтому проверка IP в приложении идёт через локальный вход sing-box, а не напрямую.

## 7. Почему sing-box, а не Xray

sing-box: готовые официальные бинарники под Android (arm64/arm/amd64), размер ≈ 25–35 МБ, все нужные протоколы (SOCKS/HTTP/SS/VMess/VLESS+Reality/Trojan, WS, gRPC, uTLS), встроенный DNS-hijack и правила маршрутизации. Xray-core крупнее при сборке из исходников и не даёт готового Android-бинарника в релизах. Ядро запускается как отдельный процесс (`libsingbox.so` из `nativeLibraryDir`), что даёт ноль памяти при выключенном VPN и изоляцию сбоев.

## 8. Если CI упал

- **Шаг «Нативные компоненты»:** проверьте, что релиз `SINGBOX_VERSION` (в `build-apk.yml`) содержит файл `sing-box-<версия>-android-arm64.tar.gz`; поправьте версию на актуальную с <https://github.com/SagerNet/sing-box/releases>.
- **ndk-build hev-socks5-tunnel:** у проекта подмодули — клонирование идёт с `--recursive`. При сбое закрепите рабочий коммит: `HEV_REF=<тег>` в `scripts/build-native.sh`.
- **Gradle:** `gradle-wrapper.jar` — бинарник, поэтому в ZIP его нет; CI ставит Gradle 8.9 через `gradle/actions/setup-gradle`. Для локальной сборки выполните `gradle wrapper`.
- Версии AGP/Kotlin/Compose в `build.gradle.kts` совместимы друг с другом (AGP 8.5.2, Kotlin 1.9.24, Compose compiler 1.5.14); меняйте их вместе.
- Полный лог — в Actions, шаг, помеченный красным.

## Структура

```
.github/workflows/build-apk.yml   сборка и релиз
scripts/build-native.sh           sing-box (скачивание) + tun2socks (ndk-build)
app/src/main/java/com/example/proxyvpn/
  vpn/       ProxyVpnService, Tun2SocksEngine, VpnController, VpnConfig
  proxy/     ProxyProfile, ProxyParser, SingBoxBridge, Socks5Client, HttpProxyClient
  telegram/  TelegramProxyApplier
  data/      ProfileRepository, SecurePrefs, ServiceLog
  ui/        MainScreen, ProfilesScreen, ProfileEditor, SettingsScreen, theme, components
app/src/main/java/hev/htproxy/    JNI-обёртка tun2socks (имя пакета задано библиотекой)
```
