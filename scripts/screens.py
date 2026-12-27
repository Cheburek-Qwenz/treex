#!/usr/bin/env python3
"""Install the release APK on an emulator, walk the main screens and save screenshots."""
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
    tap("Удалить", last=True)
    expect(f"{base}/copy.txt", present=False)
    tap("Создать")
    tap("Новая папка")
    type_text("new")
    tap("Создать", last=True)
    expect(f"{base}/new")
    shot("13-created")


def launch():
    shell(f"am start -W -n {PACKAGE}/.MainActivity")
    time.sleep(8)


def set_glass(enabled):
    """Writes the preference directly: a software GPU is too slow to walk the screens with glass."""
    shell(f"am force-stop {PACKAGE}")
    owner = shell(f"stat -c %u /data/data/{PACKAGE}").strip()
    folder = f"/data/data/{PACKAGE}/shared_prefs"
    xml = f'<map><boolean name="glass" value="{str(enabled).lower()}" /></map>'
    shell(f"mkdir -p {folder} && echo '{xml}' > {folder}/treex.xml && chown -R {owner}:{owner} {folder} && restorecon -R {folder}")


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
    launch()
    wait_out_the_software_gpu()
    shot("00-glass")
    set_glass(False)
    shell("settings put global hide_error_dialogs 1")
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
    tap("Свойства")
    shot("05-info")
    tap("Готово", last=True)
    time.sleep(2)
    tap("Готово")
    tap("Ещё")
    find("Скрытые файлы")
    shot("06-more-menu")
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
        if on_screen("Консоль"):
            break
        shell("input keyevent BACK")
        time.sleep(2)
    tap("Консоль")
    tap("Команда")
    type_text("ls%s/sdcard/Demo")
    shell("input keyevent ENTER")
    shot("18-console")
    for _ in range(2):
        shell("input keyevent BACK")
        time.sleep(2)
    tap("Корень системы")
    time.sleep(6)
    shot("19-no-root")
    shell("cmd uimode night yes")
    time.sleep(4)
    shot("20-dark")
    set_glass(True)
    shell("settings put global hide_error_dialogs 0")
    launch()
    wait_out_the_software_gpu()
    shot("21-glass-dark")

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


def open_tools_fresh():
    shell(f"am force-stop {PACKAGE}")
    launch()
    tap_starting("Свободно")
    tap("00Tools")

try:
    main()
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
sys.exit(1 if failed or f"Process: {PACKAGE}" in crash else 0)
