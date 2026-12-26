#!/usr/bin/env python3
"""Install the release APK on an emulator, walk the main screens and save screenshots."""
import pathlib
import re
import subprocess
import sys
import time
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
    tap("Ещё")
    tap("Переименовать")
    time.sleep(2)
    shell("input text copy")
    shot("13-rename")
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
    shot("14-delete")
    tap("Удалить", last=True)
    expect(f"{base}/copy.txt", present=False)
    tap("Создать")
    tap("Папку")
    time.sleep(2)
    shell("input text new")
    tap("Создать", last=True)
    expect(f"{base}/new")
    shot("15-created")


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
                       ("Проекты/treex/src/Main.kt", 9), ("заметки.txt", 2), ("архив.zip", 900),
                       ("песня.mp3", 4200), ("ролик.mp4", 8000), ("Treex.apk", 6000), ("отчёт.pdf", 300)]:
        shell(f"dd if=/dev/zero of='{base}/{name}' bs=1024 count={size}")
    shell(f"appops set {PACKAGE} MANAGE_EXTERNAL_STORAGE allow")
    shell("settings put global hide_error_dialogs 0")
    time.sleep(90)  # let the freshly booted system settle before judging the app
    adb("root", check=False)
    adb("wait-for-device")
    shell("rm -f /data/anr/*", check=False)
    adb("logcat", "-c")
    launch()
    wait_out_the_software_gpu()
    shot("00-glass")
    set_glass(False)
    shell("settings put global hide_error_dialogs 1")
    shell("input keyevent HOME")
    time.sleep(20)
    launch()
    shot("01-root")
    tap("Demo")
    shot("02-folder")
    tap("Развернуть Проекты")
    tap("Развернуть treex")
    tap("Развернуть Фото")
    shot("03-tree")
    hold("заметки.txt")
    shot("04-selection")
    tap("Ещё")
    shot("05-selection-menu")
    tap("Свойства")
    shot("06-info")
    tap("Готово")
    tap("Снять выделение")
    tap("Вид")
    find("Скрытые файлы")
    shot("07-view-menu")
    shell("input keyevent BACK")
    time.sleep(1)
    tap("Создать")
    tap("Папку")
    shot("08-new-folder")
    tap("Отмена")
    time.sleep(2)
    assert not on_screen("Папку"), "menu stayed open"
    tap("Места")
    find("Загрузки")
    shot("09-places")
    shell("input keyevent BACK")
    time.sleep(1)
    file_operations(base)
    tap("Поиск")
    time.sleep(1)
    shell("input text Main")
    shot("10-search")
    shell("cmd uimode night yes")
    time.sleep(4)
    shot("11-dark")
    set_glass(True)
    shell("settings put global hide_error_dialogs 0")
    launch()
    wait_out_the_software_gpu()
    shot("12-glass-dark")


try:
    main()
except Exception as error:  # keep whatever was captured and the reason
    print("FAILED:", repr(error))
    shot("zz-failure")
    failed = True
else:
    failed = False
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
