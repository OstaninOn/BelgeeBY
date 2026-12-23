# Политика конфиденциальности / Privacy — AA-FreeTUGA

[English](#english)

Редакция: 24 декабря 2026 г. • Приложение: `by.belgeeby.app`

## Обработка данных

AA-FreeTUGA предназначено для подключения телефона к мультимедийной системе автомобиля. Приложение обрабатывает данные для работы интерфейса, подключения, диагностики и выбранных пользователем функций. Некоторые функции обращаются к сторонним интернет-сервисам.

## Разрешения и функции

- **Местоположение:** используется для виджетов погоды и скорости при наличии разрешения Android. Скорость рассчитывается на основе данных GPS телефона. Встроенный приёмник Android Auto также может использовать местоположение в зависимости от настроек.
- **Погода:** при включённом виджете координаты округляются до двух десятичных знаков и передаются по HTTPS сервису [Open-Meteo](https://open-meteo.com/) для получения температуры, влажности, скорости ветра и погодных условий. При обычной непрерывной работе попытки запроса разделены интервалом не менее 15 минут; после изменения состояния виджета возможен новый запрос. Сервис также получает сетевые данные, включая IP-адрес. Отключение виджета прекращает новые запросы этой функции; уже начатый запрос может завершиться.
- **Микрофон:** используется для голосового ввода Android Auto.
- **USB, Bluetooth и сеть:** используются для подключения к головному устройству, передачи изображения, звука и управляющих событий в зависимости от режима подключения.
- **Уведомления и медиасессии:** используются для отображения состояния приложения и управления воспроизведением. При предоставлении доступа к уведомлениям Android приложение может обращаться к активным медиасессиям, включая название композиции, исполнителя, состояние воспроизведения и доступные команды управления.
- **Изображения и настройки:** используются для выбора пользовательских обоев и сохранения оформления. Виджеты также могут получать уровень заряда, состояние зарядки, громкость и яркость.
- **Установка приложений:** используется для установки скачанных обновлений AA-FreeTUGA с разрешения пользователя.
- **Фоновая работа:** системные разрешения могут использоваться для поддержания подключения и работы служб приложения.

## Интернет-сервисы

- **GitHub:** приложение обращается к `raw.githubusercontent.com` за манифестом обновлений и к GitHub для загрузки APK. GitHub получает обычные сетевые данные запроса. [Политика GitHub](https://docs.github.com/en/site-policy/privacy-policies/github-general-privacy-statement).
- **Встроенный браузер, YouTube и Яндекс Музыка:** при использовании этих функций соответствующие сайты могут получать IP-адрес, поисковые запросы, cookies, данные сеанса и другие сведения согласно своим политикам. [Google и YouTube](https://policies.google.com/privacy), [Яндекс](https://yandex.ru/legal/confidential/).
- **Android Auto:** обработка данных самим Android Auto регулируется политикой Google.
- **Другие внешние страницы:** при переходе по внешним ссылкам действуют политики соответствующих сервисов. В унаследованных функциях выбора местоположения могут использоваться карты OpenStreetMap.

## Диагностический журнал

Журнал хранится в памяти (до 5000 строк), системном журнале Android (logcat) и локальном кэше приложения. Для файлов предусмотрена ротация с порогом 8 МиБ и сохранением предыдущего файла. Журнал может содержать версию приложения, время событий, сведения о подключении, устройствах, ошибки и технические сообщения. Некоторые идентификаторы и секреты маскируются, однако полная анонимизация не гарантируется.

Функция экспорта журнала сохраняет текстовый файл по запросу пользователя в `Downloads/FreeTUGA/`. Сам механизм EventLog не отправляет журнал по сети. Полная очистка внутреннего журнала удаляет предыдущий файл и очищает текущий файл и память; она не удаляет ранее экспортированные копии или системный logcat. Перед отправкой журнала другим людям или публикацией в GitHub Issues проверьте его и удалите конфиденциальные сведения.

## Управление данными

Пользователь может отключать виджеты, отзывать разрешения через настройки Android, очищать данные и кэш приложения, удалять экспортированные файлы и само приложение. Удаление приложения не обязательно удаляет файлы в общей папке загрузок или данные, ранее переданные сторонним сервисам. Управление такими данными осуществляется согласно правилам соответствующих сервисов.

## Вопросы

[GitHub Issues — AA-FreeTUGA](https://github.com/OstaninOn/BelgeeBY/issues). Не публикуйте конфиденциальные данные в открытых обращениях.

---

## English

Revision: 24 December 2026 • Application: `by.belgeeby.app`

### Data processing

AA-FreeTUGA connects a phone to a vehicle infotainment system. It processes data to operate the interface, connectivity, diagnostics and user-selected features. Some features contact third-party internet services.

### Permissions and features

- **Location:** used for weather and speed widgets when Android permission is granted. Speed is derived from phone GPS data. The built-in Android Auto receiver may also use location depending on its settings.
- **Weather:** when the widget is enabled, coordinates rounded to two decimal places are sent over HTTPS to [Open-Meteo](https://open-meteo.com/) to retrieve temperature, humidity, wind speed and weather conditions. During normal continuous operation, request attempts are at least 15 minutes apart; changes in widget state may trigger a new request. The service also receives network data, including the IP address. Disabling the widget stops new requests from this feature; an existing request may finish.
- **Microphone:** used for Android Auto voice input.
- **USB, Bluetooth and networking:** used for head unit connectivity and transmission of images, audio and control events depending on the connection mode.
- **Notifications and media sessions:** used to display application status and control playback. When Android notification access is granted, the application may access active media sessions, including track title, artist, playback state and available controls.
- **Images and settings:** used to select custom wallpapers and save appearance preferences. Widgets may also access battery level, charging state, volume and brightness.
- **Installing applications:** used to install downloaded AA-FreeTUGA updates with user permission.
- **Background operation:** system permissions may be used to maintain connections and application services.

### Internet services

- **GitHub:** the application contacts `raw.githubusercontent.com` for the update manifest and GitHub to download APKs. GitHub receives ordinary network request data. [GitHub Privacy Statement](https://docs.github.com/en/site-policy/privacy-policies/github-general-privacy-statement).
- **Built-in browser, YouTube and Yandex Music:** when used, these websites may receive IP addresses, search queries, cookies, session data and other information according to their own policies. [Google and YouTube](https://policies.google.com/privacy), [Yandex](https://yandex.ru/legal/confidential/).
- **Android Auto:** data processed by Android Auto itself is governed by Google's privacy policy.
- **Other external pages:** external links are subject to the respective services' policies. Inherited location-picker features may use OpenStreetMap maps.

### Diagnostic log

The log is stored in memory (up to 5,000 lines), Android system log (logcat) and the local application cache. Files rotate at an 8 MiB threshold, retaining the previous file. Logs may contain application version, event times, connection and device information, errors and technical messages. Certain identifiers and secrets are masked, but complete anonymization is not guaranteed.

The log export feature saves a text file in `Downloads/FreeTUGA/` at the user's request. The EventLog mechanism itself does not transmit logs over the network. Full internal log clearing removes the previous file and clears the current file and memory; it does not remove previously exported copies or system logcat entries. Review and remove confidential information before sharing logs or publishing them in GitHub Issues.

### Data controls

Users can disable widgets, revoke permissions in Android settings, clear application data and cache, delete exported files and uninstall the application. Uninstalling does not necessarily remove files in shared downloads or data previously transmitted to third-party services. Such data is governed by the respective services' policies.

### Questions

[GitHub Issues — AA-FreeTUGA](https://github.com/OstaninOn/BelgeeBY/issues). Do not publish confidential information in public reports.
