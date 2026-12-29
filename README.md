<div align="center">

<img src="docs/logo.svg" width="96" alt="">

# Treex

**Проводник, в котором папки растут деревом.**

Файловый менеджер для Android: дерево прямо в списке, инструменты для наведения порядка, root и жидкое стекло.

[![Релиз](https://img.shields.io/github/v/release/Cheburek-Qwenz/treex?label=релиз&color=1C7554)](https://github.com/Cheburek-Qwenz/treex/releases/latest)
![Android 12+](https://img.shields.io/badge/Android-12%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)
[![Лицензия](https://img.shields.io/badge/лицензия-MPL--2.0-555)](LICENSE)

[**Скачать**](#скачать) · [Что внутри](#что-внутри) · [Сборка](#сборка-из-исходников) · [Как устроено](#как-устроено)

<br>

<img src="docs/images/looks.png" width="860" alt="Главный экран, дерево папок и тёмная тема">

</div>

<br>

<table>
<tr>
<td width="33%" valign="top">

### Дерево
Папки раскрываются на месте, не уводя с экрана. Видно, что где лежит.

</td>
<td width="33%" valign="top">

### Что занимает место
Карта памяти, где площадь блока равна размеру, и список самых больших файлов.

</td>
<td width="33%" valign="top">

### Дубликаты
Ищет одинаковые по содержимому файлы и удаляет лишние копии, оставляя одну.

</td>
</tr>
<tr>
<td width="33%" valign="top">

### Корзина
Удалённое можно вернуть. Перемещение туда мгновенное при любом размере.

</td>
<td width="33%" valign="top">

### Root
Свой root-сервер: системные папки, данные приложений и консоль. Без сетевых портов.

</td>
<td width="33%" valign="top">

### Своё оформление
Любой цвет, чистый чёрный, картинка на фоне, дерево или сетка, три значка.

</td>
</tr>
</table>

<div align="center">
<br>
<img src="docs/images/tools.png" width="900" alt="Большие файлы, дубликаты, приложения и настройка цвета">
<br>
<sub>Скриншоты из эмулятора. Интерфейс на <a href="https://github.com/NEORUAA/Glasmio">Glasmio</a></sub>
</div>

## Что внутри

| Раздел | Что есть |
| --- | --- |
| **Файлы** | копирование, перемещение, переименование (в том числе пачкой), создание, поиск, сортировка, избранные папки |
| **Выделение** | зажмите файл и ведите пальцем: выделится всё по пути |
| **Сеть** | FTP-сервер, MCP-сервер для ИИ-ассистента, FTP-клиент |
| **Энтузиастам** | HEX-просмотр, разбор APK (разрешения, подпись, процессоры), запуск скриптов |
| **Архивы** | ZIP, JAR и APK открываются как папки; распаковка и сжатие в ZIP |
| **Установка** | APK и наборы APKS, XAPK, APKM, обычным способом или через root |
| **Просмотр** | фото, видео, музыка, PDF, правка небольших текстовых файлов, миниатюры |
| **Инструменты** | карта места, большие файлы, дубликаты, корзина, приложения (сохранить APK, удалить), MD5, SHA-1, SHA-256 |
| **Система** | Treex виден в окнах «Открыть» и «Сохранить», долгое копирование идёт в фоне |
| **Root** | корень системы, `/data/data`, консоль, права доступа, установка без вопросов |
| **Оформление** | тема, цвет; отдельно для панелей, меню и диалогов: стекло, прозрачность, обводка, анимации; фон, вид списка, размер строк, значок |
| **Оптимизация** | одна кнопка выключает стекло, блюр, анимации, фон, миниатюры и переходы |
| **Язык** | русский |

Регистрации, рекламы и сбора данных нет. Разрешение на сеть нужно только для серверов и FTP-клиента, которые вы включаете сами.

<details>
<summary>Серверы и безопасность</summary>

Серверы выключены, пока вы их не включите, и по умолчанию работают только на чтение. FTP требует пароль, MCP требует токен. Всё удалённое по сети уходит в корзину. Ни FTP, ни MCP не шифруют трафик: включайте их только в своей сети Wi-Fi.

MCP подключается так (адрес и токен есть на экране «Серверы»):

```bash
claude mcp add --transport http treex http://АДРЕС:8765/mcp --header "Authorization: Bearer ТОКЕН"
```

</details>

## Скачать

APK лежит в [последнем релизе](https://github.com/Cheburek-Qwenz/treex/releases/latest). Нужен Android 12 или новее.

При первом запуске Treex попросит доступ ко всем файлам. Без него проводнику нечего показывать.

<details>
<summary>Root</summary>

Нужен Magisk или KernelSU. Treex запрашивает `su`, только когда вы открываете системную папку или включаете root в настройках. Сервер запускается через `app_process`, общается с приложением через stdin и stdout и завершается вместе с ним.

Root проверен в эмуляторе. На конкретных телефонах и менеджерах root поведение может отличаться, сообщайте о проблемах в Issues.

</details>

## Сборка из исходников

**На GitHub.** Сделайте форк и запустите **Actions → Build → Run workflow**.

**Локально.** Нужны JDK 21 и Android SDK с платформой 37.1:

```bash
./gradlew testDebugUnitTest assembleRelease
# APK: app/build/outputs/apk/release/
```

<details>
<summary>Постоянная подпись сборок</summary>

Чтобы новые сборки ставились поверх старых, добавьте в секреты репозитория `SIGNING_KEYSTORE_B64`: свой keystore в base64. Пароли `android`, alias `androiddebugkey`. Без секрета APK подписывается временным debug-ключом.

```bash
keytool -genkeypair -keystore my.keystore -storepass android -keypass android \
  -alias androiddebugkey -keyalg RSA -validity 10000 -dname "CN=Treex"
base64 -w0 my.keystore | gh secret set SIGNING_KEYSTORE_B64
```

Сам ключ в репозиторий не добавляйте.

</details>

## Как устроено

| Где | Что |
| --- | --- |
| `app/src/main/kotlin/com/qwenz/treex/fs` | работа с файлами на чистой JVM, покрыта тестами |
| `.../net` | FTP и MCP, тоже на чистой JVM с тестами |
| `.../root` | root-сервер и протокол между ним и приложением |
| `.../ui` | экраны на Compose и Glasmio |
| `.../viewer` | просмотрщики и редактор |
| `scripts/screens.py` | прогон приложения в эмуляторе со скриншотами |

## Участие

Баги и идеи пишите в [Issues](https://github.com/Cheburek-Qwenz/treex/issues). Сторонние ресурсы добавляйте вместе с записью в [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).

## Авторы и лицензия

Автор проекта **Qwenz** ([@Cheburek-Qwenz](https://github.com/Cheburek-Qwenz)): идея и направление. **Claude** (Anthropic) участвовал как соавтор кода. Подробнее в [`AUTHORS.md`](AUTHORS.md).

Код распространяется по [Mozilla Public License 2.0](LICENSE). Сторонние компоненты остаются под своими лицензиями: [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).
