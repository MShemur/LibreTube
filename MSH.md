# LibreTube MSH — личный форк

Форк https://github.com/libre-tube/LibreTube в репозитории https://github.com/MShemur/LibreTube.
Нужен, чтобы самим чинить ошибки, не дожидаясь апстрима.
Локальная копия: `D:\Tools\Dev\LibreTube`, ветка `master`. Remote `origin` — форк, `upstream` — оригинал.

## Чем отличается от оригинала
- Свой package id `msh.libretube` и имя «LibreTube MSH»: ставится рядом с оригинальным LibreTube, а не вместо него.
  Подписки и плейлисты переносятся через Настройки → Резервная копия (экспорт в оригинале, импорт здесь).
- Обновляется сам из Releases форка: при запуске и при возврате в приложение (не чаще раза в 5 минут) проверяет
  `releases/latest`, предлагает обновиться, скачивает APK и открывает установщик.
  Первый раз Android попросит разрешить установку из этого приложения.
- Апстримовские workflow (`build-release`, `ci` с nightly-релизами, `codeql`) удалены, вместо них `.github/workflows/android.yml`.

## Как выходят обновления
Каждый push в `master` (кроме правок `*.md`) собирает в GitHub Actions подписанный APK и публикует релиз
`v<версия>-msh.<код>`, например `v32.1-msh.1005`.
Код (versionCode) = 1000 + номер запуска Actions; приложение сравнивает его с числом после последней точки в теге.
Первая часть версии (`32.1`) — версия апстрима, из `app/build.gradle.kts`.

## Подпись
Ключ `app/signing/release.p12` (alias `libretube`), пароль рядом в `ANDROID_KEYSTORE_PASSWORD.txt`; в git их нет.
Для Actions те же данные лежат в секретах репозитория `ANDROID_KEYSTORE_B64` (содержимое `ANDROID_KEYSTORE_B64.txt`)
и `ANDROID_KEYSTORE_PASSWORD`. Ключ нельзя терять и менять: Android не ставит обновление, подписанное другим ключом.
Локально gradle берёт ключ из `keystore.properties` в корне (тоже не в git).

## Обновление из апстрима
`git fetch upstream`, `git merge upstream/master`, разрешить конфликты (обычно `app/build.gradle.kts`,
удалённые workflow — оставить удалёнными), push. Кнопку «Sync fork» на GitHub лучше не жать:
при конфликте с удалёнными workflow она не сработает.

## Локальная сборка (для проверки перед push)
D: — сетевой диск, поэтому сборка идёт в копии на `C:\LibreTubeBuild\src` (временная папка):
1. `robocopy D:\Tools\Dev\LibreTube C:\LibreTubeBuild\src /MIR /XD .git build .gradle`
2. `JAVA_HOME=C:\OneChatBuild\jdk17`, `ANDROID_HOME=C:\OneChatBuild\sdk`, `GRADLE_USER_HOME=C:\LibreTubeBuild\.gradle`,
   в `local.properties` — `sdk.dir`.
3. `.\gradlew.bat assembleRelease -PmshBuild=1001` → `app\build\outputs\apk\release\app-release.apk`.
