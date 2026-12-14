# BelgeeBY V2 — пакет 02 (QDLink framing)

Целевая база: локальный коммит 402a35f, ветка v2-core. Только BelgeeBY-V2.

Заменить три файла в app/src/main/java/io/github/queryparams/overtakelink/link/: NewPackets.java, OldPackets.java, Packets.java.
Добавить пять файлов из app/src/main/java/by/belgeeby/qdlink/ и один тест из app/src/test/java/by/belgeeby/qdlink/.
Не заменять папки целиком. Никаких удалений. Остальные файлы не затрагиваются.

Сборка: ./gradlew :app:assembleGithubDebug :app:testGithubDebugUnitTest

Проверено в среде подготовки: javac --release 8 для нового и исходного кодеков, с тестовым аналогом Kotlin DTO TouchPointers; 2000 детерминированных случайных наборов, 218756 сравнений. Новые JUnit-тесты и Android-сборку следует выполнить в проекте. Сеанс LinkSession, авторизация, USB, Open Headunit и реальные устройства не тестировались и не менялись.

Новая реализация форматирования базируется на технических параметрах и анализе предоставленных исходников; это не подтверждённая clean-room реализация и не основание для смены лицензии. Старые API сохранены в виде адаптеров. Авторские уведомления и AGPL исходного проекта сохраняются; этот пакет не устраняет весь код OvertakeLink.
