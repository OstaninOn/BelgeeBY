# BelgeeBY V2 — пакет 01: автономное сопровождение

Применять только к присланной копии BelgeeBY-V2 (applicationId by.belgeeby.v2, 1.5.3).
Скопировать файлы по относительным путям от папки, где находится gradlew. Не заменять папки целиком.

Пакет устраняет старую сетевую проверку релизов, направляет поддержку на собственный репозиторий и сохраняет авторские уведомления.
OTA отключён как для V2, так и для любых debug-сборок; включение будущего production OTA потребует явного решения.
Ссылка поддержки ведёт на OstaninOn/BelgeeBY/issues; доступность issues и публичность репозитория не проверены.
Подключение QDLink, Open Headunit, сертификаты, разрешения, подпись, версия, applicationId и UI проекции не изменены.
Код OvertakeLink остаётся. Это не полная замена ядра и не переход на новую лицензию.

Проверка на Mac: `./gradlew :app:assembleGithubDebug :app:testGithubDebugUnitTest`.
Затем проверка предпросмотра, выхода, USB на стоянке. Ничего не отправлять в GitHub.

## Файлы
- Добавить: `app/src/main/java/by/belgeeby/update/BelgeeUpdatePolicy.java`
- Заменить: `app/src/main/java/io/github/queryparams/overtakelink/UpdateCheck.java`
- Заменить: `app/src/main/java/com/andrerinas/openheadunit/utils/UpdateChecker.kt`
- Заменить: `app/src/main/java/io/github/queryparams/overtakelink/OvertakeLinkActivity.java`
- Заменить: `app/src/main/java/com/andrerinas/openheadunit/main/SupportFragment.kt`
- Заменить: `app/src/main/res/values/strings.xml`
- Заменить: `app/src/main/java/io/github/queryparams/overtakelink/OvertakeLinkService.java`
- Заменить: `app/src/main/java/io/github/queryparams/overtakelink/gap/GapService.java`
- Заменить: `app/src/main/java/com/andrerinas/openheadunit/main/AboutFragment.kt`
- Добавить: `app/src/main/assets/ADDITIONAL-TERMS.md`
- Добавить: `app/src/main/assets/COPYRIGHT_MICHAEL_REID_GPLv3AFFERO.txt`
- Заменить: `app/src/main/res/values/ol_strings.xml`
- Заменить: `app/src/main/res/values-ru/ol_strings.xml`
- Добавить: `app/src/test/java/by/belgeeby/update/BelgeeUpdatePolicyTest.java`
