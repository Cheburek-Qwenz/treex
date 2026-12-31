#!/usr/bin/env python3
"""Install the release APK on an emulator, walk the main screens and save screenshots."""
import os
import pathlib
import re
import struct
import subprocess
import sys
import time
import zipfile
import zlib
import xml.etree.ElementTree as ET

OUT = pathlib.Path("screens")
OUT.mkdir(exist_ok=True)
PACKAGE = "com.qwenz.treex"


def adb(*args, check=True):
    return subprocess.run(["adb", *args], check=check, capture_output=True).stdout


def shell(command, check=True):
    return adb("shell", command, check=check).decode(errors="replace")


def shot(name):
    time.sleep(2.5)
    (OUT / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p"))


def nodes():
    """The current screen; empty while uiautomator cannot get an idle moment."""
    shell("rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml", check=False)
    try:
        return list(ET.fromstring(adb("exec-out", "cat", "/sdcard/ui.xml", check=False)).iter("node"))
    except ET.ParseError:
        return []


def find(label, last=False):
    for _ in range(8):
        found = nodes()
        for node in reversed(found) if last else found:
            if label in (node.get("text"), node.get("content-desc")):
                x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
                return (x1 + x2) // 2, (y1 + y2) // 2
        time.sleep(2)
    raise LookupError(label)


def on_screen(label):
    return any(label in (n.get("text"), n.get("content-desc")) for n in nodes())


def wait_out_the_software_gpu():
    """Glass shaders run on the CPU here, so the system may offer to close the app."""
    for _ in range(12):
        time.sleep(10)
        if on_screen("Wait"):
            tap("Wait")


def tap(label, last=False):
    x, y = find(label, last)
    shell(f"input tap {x} {y}")


def hold(label):
    x, y = find(label)
    shell(f"input swipe {x} {y} {x} {y} 900")


def expect(path, present=True):
    for _ in range(10):
        found = shell(f"ls -d '{path}' 2>/dev/null", check=False).strip() != ""
        if found == present:
            return
        time.sleep(1)
    raise AssertionError(f"{path} should {'exist' if present else 'be gone'}")


def tap_starting(prefix):
    for _ in range(8):
        for node in nodes():
            if (node.get("text") or "").startswith(prefix):
                x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
                shell(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
                return
        time.sleep(2)
    raise LookupError(prefix)


def type_text(text):
    time.sleep(2)
    shell(f"input text '{text}'")


def root_server():
    """Starts the real server class from the installed APK under root and lists /data/data."""
    apk = shell(f"pm path {PACKAGE}").strip().split(":", 1)[1]
    server = subprocess.Popen(
        ["adb", "shell", "-T", f"CLASSPATH={apk} exec app_process /system/bin {PACKAGE}.root.RootMain"],
        stdin=subprocess.PIPE, stdout=subprocess.PIPE,
    )
    greeting = server.stdout.readline().decode().split()
    assert greeting == ["TREEX_READY", "0"], greeting
    path = b"/data/data"
    payload = struct.pack(">i", len(path)) + path
    server.stdin.write(struct.pack(">iBi", 1, 1, len(payload)) + payload)
    server.stdin.flush()
    listing = b""
    while True:
        _, kind, length = struct.unpack(">iBi", server.stdout.read(9))
        body = server.stdout.read(length)
        if kind == 100:
            break
        assert kind == 102, (kind, body)
        listing += body
    assert PACKAGE.encode() in listing
    server.stdin.close()
    server.wait(timeout=20)
    print("Root server: listed /data/data and exited when the pipe closed")


def png(width, height):
    rows = b"".join(
        b"\0" + bytes(c for x in range(width) for c in (x * 255 // width, y * 255 // height, 160))
        for y in range(height)
    )
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    header = struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header) + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b"")


def wav(seconds):
    rate = 8000
    data = bytes(128 + (60 if (i // 20) % 2 else -60) for i in range(rate * seconds))
    fmt = struct.pack("<IHHIIHH", 16, 1, 1, rate, rate, 1, 8)
    return b"RIFF" + struct.pack("<I", 36 + len(data)) + b"WAVEfmt " + fmt + b"data" + struct.pack("<I", len(data)) + data


def pdf(pages):
    objects = ["<< /Type /Catalog /Pages 2 0 R >>",
               "<< /Type /Pages /Kids [%s] /Count %d >>" % (" ".join(f"{3 + 2 * i} 0 R" for i in range(pages)), pages)]
    for i in range(pages):
        stream = f"0.2 0.4 0.9 rg 60 {600 - i * 200} 475 120 re f"
        objects.append(f"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Contents {4 + 2 * i} 0 R >>")
        objects.append(f"<< /Length {len(stream)} >>\nstream\n{stream}\nendstream")
    out = "%PDF-1.4\n"
    offsets = []
    for number, body in enumerate(objects, 1):
        offsets.append(len(out))
        out += f"{number} 0 obj\n{body}\nendobj\n"
    start = len(out)
    out += f"xref\n0 {len(objects) + 1}\n0000000000 65535 f \n"
    out += "".join(f"{offset:010d} 00000 n \n" for offset in offsets)
    out += f"trailer\n<< /Size {len(objects) + 1} /Root 1 0 R >>\nstartxref\n{start}\n%%EOF\n"
    return out.encode()


def make_tool_files():
    shell("mkdir -p /sdcard/00Tools/to")
    for name, data in [("photo.png", png(720, 960)), ("second.png", png(900, 500)), ("track.wav", wav(30)),
                       ("doc.pdf", pdf(3)), ("note.txt", b"first line\nsecond line\n")]:
        pathlib.Path(name).write_bytes(data)
        adb("push", name, f"/sdcard/00Tools/{name}")
    shell("screenrecord --time-limit 4 --size 720x1280 /sdcard/00Tools/movie.mp4", check=False)
    shell(f"cp /data/app/*/{PACKAGE}-*/base.apk /sdcard/00Tools/app.apk 2>/dev/null || "
          f"cp $(pm path {PACKAGE} | cut -d: -f2) /sdcard/00Tools/app.apk", check=False)


problems = []


def step(name, action):
    """One failed check must not hide the results of the rest."""
    try:
        action()
        print("ok:", name)
    except Exception as error:
        problems.append(name)
        print("FAILED:", name, repr(error))
        state(name)
        shot(f"zz-{name}")


def back(times=1):
    for _ in range(times):
        shell("input keyevent BACK")
        time.sleep(2)


def open_tools():
    for _ in range(5):
        if on_screen("00Tools"):
            break
        back()
    tap("00Tools")
    find("note.txt")


def view(file, name):
    tap(file)
    time.sleep(4)
    shot(name)
    back()
    find("note.txt")


def edit_text():
    tap("note.txt")
    find("Сохранить")
    shell("input tap 900 1200")
    type_text("edited")
    shot("26-editor")
    tap("Сохранить")
    time.sleep(2)
    content = shell("cat /sdcard/00Tools/note.txt")
    assert "edited" in content and "first line" in content, content
    back(2)
    find("note.txt")


def documents_provider():
    roots = shell("content query --uri content://com.qwenz.treex.documents/root")
    assert "title=Treex" in roots, roots
    children = shell("content query --uri "
                     "content://com.qwenz.treex.documents/document/%2Fstorage%2Femulated%2F0%2F00Tools/children")
    assert "photo.png" in children and "note.txt" in children, children
    outside = shell("content query --uri content://com.qwenz.treex.documents/document/%2Fdata%2Fdata 2>&1", check=False)
    assert "Row:" not in outside, outside


def system_window():
    shell("am start -W -a android.intent.action.OPEN_DOCUMENT -c android.intent.category.OPENABLE -t '*/*'")
    time.sleep(5)
    tap("Show roots")
    find("Treex")
    shot("28-system-window")
    back(3)


def picker():
    shell(f"am start -W -n {PACKAGE}/.PickActivity -a android.intent.action.GET_CONTENT "
          "-c android.intent.category.OPENABLE -t 'image/*'")
    time.sleep(6)
    find("Выберите файл")
    tap_starting("Свободно")
    tap("00Tools")
    shot("29-picker")
    tap("photo.png")
    time.sleep(3)
    assert not on_screen("Выберите файл"), "the chooser stayed open after a file was picked"


def bounce():
    drag = subprocess.Popen(["adb", "shell", "input swipe 540 700 540 1900 4000"])
    time.sleep(3)
    (OUT / "30-bounce.png").write_bytes(adb("exec-out", "screencap", "-p"))
    drag.wait()
    time.sleep(2)
    shot("31-bounce-released")


def background_copy():
    size = 700 * 1024 * 1024
    hold("big.bin")
    tap("Копировать")
    tap("to")
    tap("Вставить (1)")
    time.sleep(1.2)
    shell("input keyevent HOME")
    services = shell(f"dumpsys activity services {PACKAGE}")
    print("Service during the copy:", "OpsService" in services)
    for _ in range(60):
        found = shell("stat -c %s /sdcard/00Tools/to/big.bin 2>/dev/null", check=False).strip()
        if found == str(size):
            break
        time.sleep(2)
    else:
        raise AssertionError("the copy did not finish in the background")
    shell("rm /sdcard/00Tools/big.bin /sdcard/00Tools/to/big.bin")


def tools():
    step("open-folder", open_tools)
    shot("22-thumbnails")
    for file, name in [("photo.png", "23-image"), ("track.wav", "24-audio"), ("movie.mp4", "25-video"), ("doc.pdf", "27-pdf")]:
        step(name, lambda: view(file, name))
    step("editor", edit_text)
    step("documents", documents_provider)


def file_operations(base):
    """Copy, rename, move, delete and create through the interface, checking the disk."""
    tap("Свернуть Проекты")
    tap("Свернуть Фото")
    hold("заметки.txt")
    tap("Копировать")
    tap("Загрузки")
    tap("Вставить (1)")
    expect(f"{base}/Загрузки/заметки.txt")
    expect(f"{base}/заметки.txt")
    hold("заметки.txt")
    tap("Имя")
    type_text("copy")
    shot("11-rename")
    tap("Переименовать", last=True)
    expect(f"{base}/Загрузки/copy.txt")
    expect(f"{base}/Загрузки/заметки.txt", present=False)
    hold("copy.txt")
    tap("Вырезать")
    tap("Назад")
    tap("Вставить (1)")
    expect(f"{base}/copy.txt")
    expect(f"{base}/Загрузки/copy.txt", present=False)
    hold("copy.txt")
    tap("Удалить")
    shot("12-delete")
    tap("В корзину")
    expect(f"{base}/copy.txt", present=False)
    tap("Создать")
    tap("Новая папка")
    type_text("new")
    tap("Создать", last=True)
    expect(f"{base}/new")
    shot("13-created")


def state(title):
    """What Android thinks is on screen, and what happened to the app lately."""
    print(f"--- {title}")
    print(shell("dumpsys activity activities | grep -E 'ResumedActivity' ; dumpsys window | grep mCurrentFocus; "
                f"pidof {PACKAGE}", check=False))
    log = adb("logcat", "-d", "-t", "4000").decode(errors="replace").splitlines()
    wanted = [line for line in log if "treex" in line and re.search(
        r"ANR|Killing|Force |am_kill|died|START u0|Displayed|FATAL|not responding|crash", line)]
    print("\n".join(line[:240] for line in wanted[-25:]))


def launch():
    print(shell(f"am start -W -n {PACKAGE}/.MainActivity 2>&1", check=False).strip().replace("\n", " | "))
    time.sleep(8)


def set_glass(enabled, bars=None):
    """Writes the preference directly: a software GPU is too slow to walk the screens with glass."""
    shell(f"am force-stop {PACKAGE}")
    owner = shell(f"stat -c %u /data/data/{PACKAGE}").strip()
    folder = f"/data/data/{PACKAGE}/shared_prefs"
    kind = 0 if enabled else 2
    xml = "<map>" + "".join(f'<int name="{key}" value="{kind}" />' for key in ("menus", "dialogs"))
    xml += f'<int name="bars" value="{kind if bars is None else bars}" /></map>'
    shell(f"mkdir -p {folder} && echo '{xml}' > {folder}/treex.xml && chown -R {owner}:{owner} {folder} && restorecon -R {folder}")


def prepare():
    adb("install", "-r", "Treex.apk")
    shell(f"appops set {PACKAGE} MANAGE_EXTERNAL_STORAGE allow")
    shell(f"pm grant {PACKAGE} android.permission.POST_NOTIFICATIONS")
    shell("settings put global hide_error_dialogs 1")
    time.sleep(90)
    adb("root", check=False)
    adb("wait-for-device")
    adb("logcat", "-c")
    set_glass(False)  # before the first start: glass can take the software GPU down
    launch()
    # The software GPU needs time after the first start, or the next one is killed as frozen.
    shell("input keyevent HOME")
    time.sleep(60)
    launch()
    time.sleep(30)


def only(names):
    """A short run of chosen steps, for fixing one screen without the whole walk."""
    prepare()
    shell("mkdir -p /sdcard/00Tools /sdcard/Demo")
    shell("dd if=/dev/urandom of=/sdcard/00Tools/big.bin bs=1048576 count=60")
    shell("dd if=/dev/urandom of=/sdcard/Demo/clip.mp4 bs=1048576 count=25")
    make_tool_files()
    for name in names:
        step(name, globals()[name])


def main():
    adb("install", "-r", "Treex.apk")
    base = "/sdcard/Demo"
    for folder in ["Фото/2025", "Фото/2026", "Проекты/treex/src", "Загрузки"]:
        shell(f"mkdir -p '{base}/{folder}'")
    for name, size in [("Фото/2026/зима.jpg", 120), ("Фото/обложка.png", 40), ("Проекты/treex/README.md", 4),
                       ("Проекты/treex/src/Main.kt", 9), ("заметки.txt", 2),
                       ("песня.mp3", 4200), ("ролик.mp4", 8000), ("Treex.apk", 6000), ("отчёт.pdf", 300)]:
        shell(f"dd if=/dev/zero of='{base}/{name}' bs=1024 count={size}")
    with zipfile.ZipFile("demo.zip", "w") as archive:
        archive.writestr("документы/письмо.txt", "привет")
        archive.writestr("readme.txt", "zip")
    adb("push", "demo.zip", f"{base}/архив.zip")
    make_tool_files()
    shell(f"appops set {PACKAGE} MANAGE_EXTERNAL_STORAGE allow")
    shell(f"pm grant {PACKAGE} android.permission.POST_NOTIFICATIONS")
    shell("settings put global hide_error_dialogs 0")
    time.sleep(90)  # let the freshly booted system settle before judging the app
    adb("root", check=False)
    adb("wait-for-device")
    shell("rm -f /data/anr/*", check=False)
    adb("logcat", "-c")
    root_server()
    # Glass is off from the first start: on the software GPU it can take the emulator down.
    set_glass(False)
    shell("settings put global hide_error_dialogs 1")
    launch()
    time.sleep(20)
    shell("input keyevent HOME")
    time.sleep(20)
    launch()
    shot("01-home")
    tap_starting("Свободно")
    tap("Demo")
    shot("02-folder")
    tap("Развернуть Проекты")
    tap("Развернуть treex")
    tap("Развернуть Фото")
    shot("03-tree")
    hold("заметки.txt")
    shot("04-selection")
    tap("Ещё")
    find("Свойства")
    shot("04b-actions-menu")
    tap("Свойства")
    shot("05-info")
    tap("Готово", last=True)
    time.sleep(2)
    tap("Отменить выбор")
    tap("Ещё")
    tap("Сортировка")
    find("Сначала новые")
    shot("06-sort-menu")
    tap("Вид")
    find("Скрытые файлы")
    shot("06-view-menu")
    shell("input keyevent BACK")
    time.sleep(2)
    tap("Создать")
    shot("07-create-menu")
    tap("Новая папка")
    shot("08-new-folder")
    tap("Отмена")
    time.sleep(2)
    file_operations(base)
    tap("архив.zip")
    find("readme.txt")
    shot("14-zip")
    tap("Назад")
    time.sleep(2)
    tap("Поиск")
    type_text("Main")
    find("Main.kt")
    shot("15-search")
    for _ in range(2):  # the first press hides the keyboard, the second closes search
        shell("input keyevent BACK")
        time.sleep(2)
    assert on_screen("архив.zip"), "Back did not return from search to the open folder"
    tools()
    tap("Настройки")
    shot("16-settings")
    shell("input swipe 540 1900 540 500 300")
    shot("17-settings-more")
    shell("input tap 128 2260")  # the tab bar folds while scrolling; this is the folded button
    time.sleep(3)
    shot("17b-unfolded")
    tap("Обзор")
    time.sleep(2)
    shell("input tap 270 2330")  # tapping the selected tab again returns to its first page
    shot("17c-reselect")
    for _ in range(4):
        if on_screen("Что занимает место"):
            break
        shell("input keyevent BACK")
        time.sleep(2)
    scroll_to("Консоль")
    tap("Консоль")
    tap("Команда")
    type_text("ls%s/sdcard/Demo")
    shell("input keyevent ENTER")
    shot("18-console")
    for _ in range(2):
        shell("input keyevent BACK")
        time.sleep(2)
    scroll_to("Корень системы")
    tap("Корень системы")
    time.sleep(6)
    shot("19-no-root")
    shell("cmd uimode night yes")
    time.sleep(4)
    shot("20-dark")

    # Checks that leave the app: run last so they cannot disturb the walk above.
    shell("settings put global hide_error_dialogs 1")
    shell("cmd uimode night no")
    set_glass(False)
    launch()
    step("bounce", bounce)
    step("picker", picker)
    step("system-window", system_window)
    shell("dd if=/dev/zero of=/sdcard/00Tools/big.bin bs=1048576 count=700")
    step("background-copy", lambda: (open_tools_fresh(), background_copy()))
    step("usage-map", usage_map)
    step("big-files", big_files_and_speed)
    step("restore", restore_from_bin)
    step("zip", pack_zip)
    step("checksums", checksums)
    step("rename-many", rename_many)
    step("duplicates", remove_duplicates)
    step("apps", save_apk)
    step("look", look_page)
    step("drag-select", drag_select)
    step("servers", servers)
    step("inspect", inspect_files)
    step("web_and_grep", web_and_grep)
    step("elastic", elastic)
    step("editor_tools", editor_tools)
    step("recent_files", recent_files)
    step("themes", themes)
    step("customised", customised)
    step("install", install_bundle)
    step("pm-commands", pm_commands)


def glass_shots():
    """Run after the logs are saved: the emulator may not survive this."""
    shell("cmd uimode night yes")
    set_glass(True)
    shell("settings put global hide_error_dialogs 0")
    launch()
    wait_out_the_software_gpu()
    shot("21-glass-dark")
    tap_starting("Свободно")
    tap("Ещё")
    time.sleep(5)
    shot("21b-glass-menu")


def scroll_to(label):
    """Brings a row above the bottom bar."""
    for _ in range(14):
        for node in nodes():
            if label in (node.get("text"), node.get("content-desc")):
                y = int(re.findall(r"\d+", node.get("bounds"))[1])
                if y < 2000:
                    return
        # A slow drag: a fling would carry the row past the top of the screen.
        shell("input swipe 540 1500 540 1100 1500")
        time.sleep(2)
    raise LookupError(label)


def fresh(entry=None):
    for _ in range(3):
        shell(f"am force-stop {PACKAGE}")
        launch()
        if on_screen("Обзор"):
            break
    if entry:
        scroll_to(entry)
        tap(entry)


def usage_map():
    fresh("Что занимает место")
    find("Пересчитать")
    time.sleep(5)
    shot("32-usage")
    scroll_to("00Tools")
    tap("00Tools", last=True)
    time.sleep(3)
    shot("33-usage-folder")
    find("Пересчитать")


def restore_from_bin():
    fresh("Корзина")
    find("copy.txt")
    shot("34-bin")
    tap("copy.txt")
    tap("Восстановить")
    expect("/sdcard/Demo/copy.txt")


def pack_zip():
    open_tools_fresh()
    hold("note.txt")
    tap("Ещё", last=True)
    find("Свойства")
    shot("35-actions")
    tap("Сжать в ZIP")
    time.sleep(4)  # the keyboard pushes the window up
    shot("35b-zip-name")
    tap("Сжать")
    expect("/sdcard/00Tools/note.zip")
    listing = shell("unzip -l /sdcard/00Tools/note.zip")
    assert "note.txt" in listing, listing


def rename_many():
    open_tools_fresh()
    hold("photo.png")
    tap("second.png")
    tap("Имя")
    shot("36-rename-many")
    tap("Готово", last=True)
    expect("/sdcard/00Tools/photo 1.png")
    expect("/sdcard/00Tools/second 2.png")
    expect("/sdcard/00Tools/photo.png", present=False)


def checksums():
    open_tools_fresh()
    hold("doc.pdf")
    tap("Ещё", last=True)
    tap("Свойства")
    tap("Суммы")
    expected = shell("sha256sum /sdcard/00Tools/doc.pdf").split()[0]
    for _ in range(5):
        if any(expected in (n.get("text") or "") for n in nodes()):
            break
        time.sleep(2)
    else:
        raise AssertionError("SHA-256 differs or is not shown")
    shot("37-checksums")


def remove_duplicates():
    shell("mkdir -p /sdcard/00Dup")
    shell("dd if=/dev/urandom of=/sdcard/00Dup/a.bin bs=1048576 count=9")
    shell("cp /sdcard/00Dup/a.bin /sdcard/00Dup/b.bin")
    shell("cp /sdcard/00Dup/a.bin /sdcard/00Dup/c.bin")
    fresh("Дубликаты")
    find("Отметить лишние")
    tap("Отметить лишние")
    shot("38-duplicates")
    tap_starting("Удалить отмеченные")
    tap("В корзину")
    time.sleep(3)
    left = shell("ls /sdcard/00Dup").split()
    assert len(left) == 1, left


def save_apk():
    fresh("Приложения")
    find("Treex", last=True)
    shot("39-apps")
    scroll_to("Treex")
    tap("Treex", last=True)
    shot("40-app")
    tap("Сохранить APK в Загрузки")
    expect("/sdcard/Download/Treex 0.10.0.apk")


def look_page():
    fresh()
    tap("Настройки")
    scroll_to("Оформление")
    tap("Оформление")
    shot("41-look")
    scroll_to("Свой")
    tap("Свой")
    find("Оттенок")
    shot("42-own-color")
    scroll_to("Обводка панелей")
    shot("42b-glass-settings")
    scroll_to("Вибрация при выделении")
    shot("42c-motion-settings")
    scroll_to("Сетка")
    tap("Сетка")
    shot("43-look-list")
    scroll_to("Ночь")
    shot("44-look-icons")
    tap("Ночь")
    time.sleep(3)
    resolved = shell("cmd package resolve-activity --brief -a android.intent.action.MAIN "
                     f"-c android.intent.category.LAUNCHER {PACKAGE}")
    assert "IconNight" in resolved, resolved


def customised():
    """Every option at once: wallpaper, own colour, black theme, grid, favourites."""
    shell(f"am force-stop {PACKAGE}")
    owner = shell(f"stat -c %u /data/data/{PACKAGE}").strip()
    pathlib.Path("wall.png").write_bytes(png(1080, 2200))
    adb("push", "wall.png", "/sdcard/wall.png")
    home = f"/data/data/{PACKAGE}"
    xml = ('<map><int name="bars" value="2" /><int name="menus" value="2" /><int name="dialogs" value="2" /><int name="appearance" value="2" />'
           '<int name="accent" value="7" /><float name="hue" value="28.0" /><boolean name="black" value="true" />'
           '<long name="wallpaper" value="1" /><float name="dim" value="0.55" /><boolean name="colorful" value="true" />'
           '<string name="favorites">/storage/emulated/0/Demo</string></map>')
    pathlib.Path("treex.xml").write_text(xml)
    adb("push", "treex.xml", "/sdcard/treex.xml")
    shell(f"mkdir -p {home}/files {home}/shared_prefs && cp /sdcard/treex.xml {home}/shared_prefs/treex.xml "
          f"&& cp /sdcard/wall.png {home}/files/wallpaper && chown -R {owner}:{owner} {home}/files {home}/shared_prefs "
          f"&& restorecon -R {home}")
    launch()
    shot("45-custom-home")
    tap_starting("Свободно")
    tap("Demo")
    tap("Развернуть Проекты")
    shot("46-custom-tree")
    tap("Ещё")
    tap("Вид")
    tap("Сетка")
    back()
    shot("47-custom-grid")


def big_files_and_speed():
    shell("mkdir -p /sdcard/Demo && dd if=/dev/zero of=/sdcard/Demo/huge.mp4 bs=1048576 count=40")
    fresh("Что занимает место")
    find("Пересчитать")
    time.sleep(5)
    tap("Большие файлы")
    find("huge.mp4")
    shot("48-big-files")
    fresh()
    shot("49-home")
    tap("Оптимизация")
    shot("50-optimized")
    prefs = shell(f"cat /data/data/{PACKAGE}/shared_prefs/treex.xml")
    assert 'name="turbo" value="true"' in prefs, prefs
    tap_starting("Свободно")
    tap("Demo")
    find("huge.mp4")
    shot("51-optimized-folder")
    tap("Ещё")
    shot("51b-optimized-menu")
    back()
    fresh()
    tap("Оптимизация")
    # The preference is written in the background; the next step must not stop the app before it lands.
    time.sleep(3)
    prefs = shell(f"cat /data/data/{PACKAGE}/shared_prefs/treex.xml")
    assert 'name="turbo" value="false"' in prefs, prefs


def updated():
    return re.findall(r"lastUpdateTime=(.*)", shell(f"dumpsys package {PACKAGE}"))[0].strip()


def install_bundle():
    """Installs a split bundle through the app: first by the app itself, over itself."""
    with zipfile.ZipFile("bundle.apks", "w") as archive:
        archive.write("Treex.apk", "base.apk")
    shell("mkdir -p /sdcard/00Tools")
    adb("push", "bundle.apks", "/sdcard/00Tools/bundle.apks")
    shell(f"appops set {PACKAGE} REQUEST_INSTALL_PACKAGES allow")
    open_tools_fresh()
    tap("bundle.apks")
    find("Обновить")
    find("Открыть как папку")
    shot("52-install")
    before = updated()
    time.sleep(2)
    tap("Обновить")
    time.sleep(5)
    shot("53-install-confirm")
    tap("Update")
    for _ in range(30):
        time.sleep(2)
        if updated() != before:
            return
    raise AssertionError("the app was not updated")


def pm_commands():
    """The commands of the root install, against the real package manager."""
    shell("cp /sdcard/00Tools/bundle.apks /data/local/tmp/b.zip && cd /data/local/tmp && unzip -o b.zip base.apk")
    size = shell("stat -c %s /data/local/tmp/base.apk").strip()
    out = shell("cd /data/local/tmp && s=$(pm install-create -r) && i=${s##*\\[} && i=${i%%\\]*} && "
                f"cat base.apk | pm install-write -S {size} $i part0.apk - && pm install-commit $i", check=False)
    assert out.count("Success") >= 1, out


def drag_select():
    """Hold an item and slide: everything in between is selected, in a list and in a grid."""
    shell("mkdir -p /sdcard/00Drag/aaa /sdcard/00Drag/bbb /sdcard/00Drag/ccc")

    def slide():
        x1, y1 = find("aaa")
        x2, y2 = find("ccc")
        shell(f"input motionevent DOWN {x1} {y1}")
        time.sleep(1)
        for i in range(1, 9):
            shell(f"input motionevent MOVE {x1 + (x2 - x1) * i // 8} {y1 + (y2 - y1) * i // 8}")
        shell(f"input motionevent UP {x2} {y2}")
        find("Выбрано: 3")

    fresh()
    tap_starting("Свободно")
    tap("00Drag")
    slide()
    shot("54-drag-select")
    tap("Отменить выбор")
    time.sleep(2)
    tap("Ещё")
    tap("Вид")
    tap("Сетка" if not is_grid() else "Список")
    back()
    slide()
    shot("54b-drag-select-grid")


def is_grid():
    return "grid\" value=\"true" in shell(f"cat /data/data/{PACKAGE}/shared_prefs/treex.xml")


def elastic():
    """A menu pulled by the finger follows it and stretches; letting go must not press a row."""
    fresh()
    tap_starting("Свободно")
    tap("Demo")
    tap("Ещё")
    x, y = find("Консоль здесь")
    shot("59-menu-rest")
    shell(f"input motionevent DOWN {x} {y}")
    for i in range(1, 7):
        shell(f"input motionevent MOVE {x - 60 * i} {y + 120 * i}")
    shot("59b-menu-pulled")
    pulled = find("Консоль здесь")
    shell(f"input motionevent UP {x - 360} {y + 720}")
    time.sleep(2)
    assert on_screen("Консоль здесь"), "pulling the menu closed it or pressed a row"
    assert pulled != (x, y), f"the menu did not follow the finger: {pulled}"
    # Hold on one row, slide to another and lift: the one under the finger is chosen.
    x1, y1 = find("Выбрать")
    x2, y2 = find("Сортировка")
    shell(f"input motionevent DOWN {x1} {y1}")
    for i in range(1, 6):
        shell(f"input motionevent MOVE {x1 + (x2 - x1) * i // 5} {y1 + (y2 - y1) * i // 5}")
    shot("59c-menu-slide")
    shell(f"input motionevent UP {x2} {y2}")
    time.sleep(2)
    assert on_screen("Сначала новые"), "sliding to a row and lifting did not choose it"
    back()
    # One motion: hold the header button, slide into the menu that opens, lift.
    time.sleep(2)
    bx, by = find("Ещё")
    shell(f"input motionevent DOWN {bx} {by}")
    time.sleep(1)
    x, y = find("Сортировка")
    for i in range(1, 6):
        shell(f"input motionevent MOVE {bx + (x - bx) * i // 5} {by + (y - by) * i // 5}")
    shot("59d-menu-one-motion")
    shell(f"input motionevent UP {x} {y}")
    time.sleep(2)
    assert on_screen("Сначала новые"), "one motion from the button did not choose the row"
    back()


def glass_elastic():
    """The glass menu and window, pulled by the finger."""
    # Only the menu and the window are glass: with the bars too the software GPU cannot keep up.
    set_glass(True, bars=2)
    shell("settings put global hide_error_dialogs 0")
    launch()

    def settle():
        for _ in range(12):
            time.sleep(8)
            if not on_screen("Wait"):
                return
            tap("Wait")

    settle()
    shot("60-glass-home")
    tap_starting("Свободно")
    settle()
    tap("Demo")
    settle()
    tap("Ещё")
    settle()
    x, y = find("Консоль здесь")
    shot("60b-glass-menu")
    shell(f"input motionevent DOWN {x} {y}")
    for i in range(1, 5):
        shell(f"input motionevent MOVE {x - 90 * i} {y + 180 * i}")
    shot("60c-glass-menu-pulled")
    shell(f"input motionevent UP {x - 360} {y + 720}")
    settle()
    tap("Перейти по пути")
    settle()
    shot("60d-glass-dialog")


def clear_field(length):
    shell("input keyevent KEYCODE_MOVE_END " + "KEYCODE_DEL " * length)


def servers():
    """Both servers from the computer's side, then the app's own FTP client against the app."""
    import ftplib
    import json
    import urllib.request

    fresh("Серверы и доступ по Wi-Fi")
    tap("FTP-сервер")
    scroll_to("MCP-сервер")
    tap("MCP-сервер")
    scroll_to("Токен")
    shot("55-servers")
    prefs = shell(f"cat /data/data/{PACKAGE}/shared_prefs/treex.xml")
    password = re.search(r'name="ftp_password">([^<]+)<', prefs)[1]
    token = re.search(r'name="mcp_token">([^<]+)<', prefs)[1]

    adb("forward", "tcp:8765", "tcp:8765")
    request = {"jsonrpc": "2.0", "id": 1, "method": "tools/call",
               "params": {"name": "list_directory", "arguments": {"path": "/"}}}
    answer = urllib.request.urlopen(urllib.request.Request(
        "http://127.0.0.1:8765/mcp", json.dumps(request).encode(),
        {"Authorization": f"Bearer {token}", "Content-Type": "application/json"}), timeout=60)
    text = json.load(answer)["result"]["content"][0]["text"]
    assert "Demo/" in text, text

    class Forwarded(ftplib.FTP):
        def makepasv(self):
            host, port = super().makepasv()
            adb("forward", f"tcp:{port}", f"tcp:{port}")
            return host, port

    adb("forward", "tcp:2121", "tcp:2121")
    client = Forwarded()
    client.encoding = "utf-8"
    client.connect("127.0.0.1", 2121, timeout=60)
    client.login("treex", password)
    assert "Demo" in client.nlst("/"), client.nlst("/")
    client.quit()

    back()
    scroll_to("FTP-клиент")
    tap("FTP-клиент")
    tap("Адрес сервера")
    type_text("127.0.0.1")
    tap("21")
    clear_field(5)
    type_text("2121")
    tap("anonymous")
    clear_field(12)
    type_text("treex")
    tap("Пароль")
    type_text(password)
    back()
    tap("Подключиться")
    find("Demo")
    shot("56-ftp-client")


def web_and_grep():
    """The browser access from the computer's side, then a search inside files."""
    import base64
    import urllib.error
    import urllib.request

    shell("mkdir -p /sdcard/00Web && echo 'first line' > /sdcard/00Web/a.txt && echo 'the needle is here' >> /sdcard/00Web/a.txt")
    fresh("Серверы и доступ по Wi-Fi")
    tap("Доступ из браузера")
    find("Пароль")
    shot("61-web")
    prefs = shell(f"cat /data/data/{PACKAGE}/shared_prefs/treex.xml")
    password = re.search(r'name="ftp_password">([^<]+)<', prefs)[1]
    adb("forward", "tcp:8080", "tcp:8080")
    url = "http://127.0.0.1:8080/00Web"
    try:
        urllib.request.urlopen(url, timeout=60)
        raise AssertionError("opened without a password")
    except urllib.error.HTTPError as error:
        assert error.code == 401, error.code
    auth = {"Authorization": "Basic " + base64.b64encode(f"treex:{password}".encode()).decode()}
    page = urllib.request.urlopen(urllib.request.Request(url, headers=auth), timeout=60).read().decode()
    assert "a.txt" in page, page
    data = urllib.request.urlopen(urllib.request.Request(url + "/a.txt", headers=auth), timeout=60).read()
    assert b"needle" in data, data
    tap("Доступ из браузера")

    fresh()
    tap_starting("Свободно")
    tap("00Web")
    tap("Поиск")
    time.sleep(2)
    type_text("needle")
    tap("Внутри файлов")
    find("a.txt")
    shot("62-grep")


def inspect_files():
    open_tools_fresh()
    hold("note.txt")
    tap("Ещё", last=True)
    tap("HEX-просмотр")
    time.sleep(3)
    shot("57-hex")
    back()
    hold("app.apk")
    tap("Ещё", last=True)
    tap("Разобрать APK")
    find("Пакет")
    shot("58-apk")


def open_tools_fresh():
    shell(f"am force-stop {PACKAGE}")
    launch()
    tap_starting("Свободно")
    tap("00Tools")

def text_fields():
    found = []
    for node in nodes():
        if node.get("class") == "android.widget.EditText":
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
            found.append(((x1 + x2) // 2, (y1 + y2) // 2))
    return found


def editor_tools():
    """A script with colours: find in it, replace every match, save, undo."""
    pathlib.Path("code.sh").write_bytes(
        b'#!/system/bin/sh\n# greets twice\nname="alpha"\nif [ 1 -gt 0 ]; then\n  echo "alpha" 42\nfi\n')
    adb("push", "code.sh", "/sdcard/00Tools/code.sh")
    open_tools_fresh()
    tap("code.sh")
    find("Сохранить")
    shot("61-editor-colours")
    tap("Найти в тексте")
    time.sleep(2)
    x, y = text_fields()[0]
    shell(f"input tap {x} {y}")
    type_text("alpha")
    find("1/2")
    tap("Следующее")
    find("2/2")
    shot("61b-editor-find")
    x, y = text_fields()[1]
    shell(f"input tap {x} {y}")
    type_text("omega")
    tap("Все")
    find("0/0")
    shot("61c-editor-replaced")
    tap("Сохранить")
    time.sleep(2)
    content = shell("cat /sdcard/00Tools/code.sh")
    assert content.count("omega") == 2 and "alpha" not in content, content
    tap("Отменить правку")
    tap("Сохранить")
    time.sleep(2)
    content = shell("cat /sdcard/00Tools/code.sh")
    assert content.count("alpha") == 2, content
    tap("Перенос строк: нет")
    find("Перенос строк: да")
    shot("61d-editor-wrapped")
    tap("Перенос строк: да")


def recent_files():
    shell("mkdir -p /sdcard/Download && echo hello > /sdcard/Download/newest.txt")
    fresh("Недавние файлы")
    find("newest.txt")
    shot("62-recent")
    tap("newest.txt")
    find("Найти в тексте")
    back()
    find("newest.txt")


def themes():
    """Only themes with solid or frosted-free panels: glass would take the software GPU down."""
    set_glass(False)
    fresh()
    tap("Настройки")
    scroll_to("Оформление")
    tap("Оформление")
    find("Хакер")
    shot("63-themes")
    tap("Хакер")
    time.sleep(3)
    prefs = shell(f"cat /data/data/{PACKAGE}/shared_prefs/treex.xml")
    assert 'name="bars" value="2"' in prefs and 'name="menus" value="2"' in prefs, prefs
    shot("63b-theme-chosen")
    fresh()
    shot("63c-theme-home")
    tap_starting("Свободно")
    tap("00Tools")
    shot("63d-theme-folder")
    set_glass(False)

try:
    chosen = os.environ.get("SCREENS_ONLY", "").split()
    only(chosen) if chosen else main()
except Exception as error:  # keep whatever was captured and the reason
    print("FAILED:", repr(error))
    shot("zz-failure")
    failed = True
else:
    failed = bool(problems)
crash = adb("logcat", "-d", "-b", "crash").decode(errors="replace")
(OUT / "crash.txt").write_text(crash)
print(crash)
log = adb("logcat", "-d").decode(errors="replace").splitlines()
anr = [line for line in log if "ANR in" in line or "Skipped " in line or "Davey" in line]
(OUT / "slow.txt").write_text("\n".join(anr))
print("\n".join(anr))
traces = shell("cat /data/anr/* 2>/dev/null", check=False)
blocks = re.findall(r'Cmd line: com\.qwenz\.treex.*?("main" .*?)\n\n', traces, re.S)
(OUT / "anr.txt").write_text("\n\n".join(blocks))
print("\n\n".join(blocks[:2]))
(OUT / "gfx.txt").write_text(shell(f"dumpsys gfxinfo {PACKAGE}", check=False)[:4000])
if not os.environ.get("SCREENS_ONLY", "").split():
    try:
        glass_shots()
    except Exception as error:
        print("glass screens skipped:", repr(error))
sys.exit(1 if failed or f"Process: {PACKAGE}" in crash else 0)
