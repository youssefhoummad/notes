#!/usr/bin/env python3
"""Walks the notes app on the emulator and photographs the two fixed flows.

Nothing here touches the app's source: it installs the APK it is given and
drives the screens through adb, finding every control by its accessibility
tree (resource-id or text), not by hard-coded coordinates.

Usage: tools/ui_run.py <apk> <label>
       label = before | after   (prefixes the screenshot names)
"""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PKG = "com.temzit.notes"
APK = sys.argv[1] if len(sys.argv) > 1 else "app/build/outputs/apk/debug/app-debug.apk"
LABEL = sys.argv[2] if len(sys.argv) > 2 else "after"
SHOTS = os.environ.get("SHOTS", "shots")
results = []

# Arabic UI strings the driver has to recognise (the app is Arabic by default)
DELETE = "حذف"
OK = "حسنا"
ALL = "الكل"
BIN_TITLE = "سلة المحذوفات"
TASKS = "المهام"
NOTES = "الملاحظات"


def run(args, timeout=180):
    p = subprocess.run(args, capture_output=True, text=True, timeout=timeout)
    return p.stdout + p.stderr


def adb(*args, timeout=180):
    return run(["adb", *args], timeout=timeout)


def shell(cmd, timeout=180):
    return adb("shell", cmd, timeout=timeout)


def check(name, ok, detail=""):
    results.append((name, bool(ok), detail))
    print(("PASS " if ok else "FAIL ") + name + ((" :: " + detail) if detail else ""))


def shot(name):
    os.makedirs(SHOTS, exist_ok=True)
    path = os.path.join(SHOTS, "%s-%s.png" % (LABEL, name))
    with open(path, "wb") as f:
        subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=f, timeout=180)
    print("shot", path, os.path.getsize(path), "bytes")
    return path


def dump():
    for _ in range(4):
        shell("uiautomator dump /sdcard/ui.xml >/dev/null 2>&1")
        xml = adb("exec-out", "cat", "/sdcard/ui.xml")
        if "<hierarchy" in xml:
            return xml
        time.sleep(0.5)
    return ""


def nodes(xml=None):
    xml = dump() if xml is None else xml
    if not xml:
        return []
    try:
        root = ET.fromstring(xml[xml.index("<hierarchy"):])
    except Exception:
        return []
    out = []
    for n in root.iter("node"):
        b = re.findall(r"-?\d+", n.get("bounds", ""))
        if len(b) != 4:
            continue
        out.append({
            "text": n.get("text", ""),
            "id": n.get("resource-id", ""),
            "cls": n.get("class", ""),
            "bounds": tuple(int(v) for v in b),
            "center": ((int(b[0]) + int(b[2])) // 2, (int(b[1]) + int(b[3])) // 2),
        })
    return out


def tap(x, y):
    shell("input tap %d %d" % (x, y))


def tap_node(n):
    tap(*n["center"])


def find(ns, id=None, text=None, cls=None, last=False):
    hits = []
    for n in ns:
        if id is not None and not n["id"].endswith(id):
            continue
        if text is not None and n["text"] != text:
            continue
        if cls is not None and n["cls"] != cls:
            continue
        hits.append(n)
    if not hits:
        return None
    return hits[-1] if last else hits[0]


def wait_id(id, timeout=15):
    end = time.time() + timeout
    while time.time() < end:
        n = find(nodes(), id=id)
        if n:
            return n
        time.sleep(0.7)
    return None


def tap_id(id, timeout=15):
    n = wait_id(id, timeout)
    if not n:
        check("tap %s" % id, False, "not on screen")
        return False
    tap_node(n)
    return True


def tap_text(text, timeout=15, last=True):
    end = time.time() + timeout
    while time.time() < end:
        n = find(nodes(), text=text, last=last)
        if n:
            tap_node(n)
            return True
        time.sleep(0.7)
    check("tap text %s" % text, False, "not on screen")
    return False


def tap_id_or_text(id, text, timeout=15):
    """Tap a control by resource-id, falling back to its label."""
    n = wait_id(id, timeout)
    if n is not None:
        tap_node(n)
        return True
    return tap_text(text, 3)


def dialog_button(text):
    """An AlertDialog button by its label (the buttons are real Buttons)."""
    for n in reversed(nodes()):
        if n["cls"] == "android.widget.Button" and n["text"] == text:
            tap_node(n)
            return True
    return False


def type_text(s):
    shell("input text '%s'" % s)


def back_until_list():
    for _ in range(6):
        ns = nodes()
        if find(ns, id="recycler") and not find(ns, id="surface"):
            return True
        shell("input keyevent 4")
        time.sleep(1.2)
    return False


def launch():
    shell("am force-stop %s" % PKG)
    shell("am start -W -n %s/.MainActivity" % PKG)
    time.sleep(1.5)
    # a fresh install opens the welcome pages first: skip them
    skip = find(nodes(), id="welcomeSkip")
    if skip is not None:
        tap_node(skip)
        time.sleep(1.5)
    return wait_id("fab", 20) is not None


def on_screen(text):
    return find(nodes(), text=text) is not None


def open_bin():
    """Settings -> the bin row, which sits below the fold on a phone."""
    tap_id("btnSettings")
    wait_id("btnBackSettings")
    if wait_id("rowBin", 3) is None:
        for _ in range(5):
            shell("input swipe 364 1200 364 500 300")
            time.sleep(1)
            if wait_id("rowBin", 2) is not None:
                break
    if not tap_id_or_text("rowBin", BIN_TITLE):
        return False
    return wait_id("recyclerBin") is not None


def flow_delete_from_editor():
    """A task deleted from its own editor must land in the bin, and stay there
    after the editor saves on the way out."""
    check("launch", launch())
    tap_id_or_text("tabTasks", TASKS)
    time.sleep(1)
    tap_id("fab")
    wait_id("editTitle")
    tap_id("editTitle")
    type_text("SweepTask")
    shell("input keyevent 66")          # Enter in the title moves to the body
    time.sleep(0.6)
    type_text("first item")
    time.sleep(0.6)
    back_until_list()
    time.sleep(1.5)
    check("task created and listed", on_screen("SweepTask"))
    shot("01-task-in-list")

    # open it and delete it from the editor (its own delete button)
    tap_text("SweepTask")
    check("task editor open", wait_id("surface") is not None)
    time.sleep(1)
    tap_id("btnDeleteTask")
    time.sleep(1.2)
    check("confirm dialog delete pressed", dialog_button(DELETE))
    time.sleep(2.5)
    back_until_list()
    time.sleep(1.5)
    gone = not on_screen("SweepTask")
    check("deleted task is gone from the list", gone)
    shot("02-list-after-delete")

    # the bin must hold it
    check("bin screen", open_bin())
    time.sleep(1.2)
    check("deleted task is in the bin", on_screen("SweepTask"))
    shot("03-bin-holds-the-task")
    shell("input keyevent 4")
    time.sleep(1)
    shell("input keyevent 4")
    time.sleep(1)


def category_flow():
    """Deleting the category you are filtering by must fall back to all notes,
    not leave an empty screen filtered by an id that no longer exists."""
    check("launch (category)", launch())
    tap_id_or_text("tabNotes", NOTES)
    time.sleep(1)
    tap_id("fab")
    wait_id("editTitle")
    tap_id("editTitle")
    type_text("KeepMe")
    time.sleep(0.5)
    back_until_list()
    time.sleep(1.5)
    check("note created", on_screen("KeepMe"))

    tap_id("btnFolders")
    check("categories screen", wait_id("btnAddCat") is not None)
    tap_id("btnAddCat")
    time.sleep(1)
    ns = nodes()
    ed = find(ns, cls="android.widget.EditText")
    if ed is None:
        check("category name field", False)
        return
    tap_node(ed)
    type_text("Temp")
    time.sleep(0.5)
    check("category saved", dialog_button(OK))
    time.sleep(1.5)
    shot("04-category-added")
    back_until_list()
    time.sleep(1)

    tap_text("Temp")
    time.sleep(1.5)
    check("filtering by the new category hides the note", not on_screen("KeepMe"))
    shot("05-filtered-empty")

    tap_id("btnFolders")
    wait_id("recyclerCats")
    time.sleep(1)
    ns = nodes()
    row = find(ns, text="Temp")
    if row is None:
        check("category row", False)
        return
    top, bottom = row["bounds"][1], row["bounds"][3]
    kill = None
    for n in ns:
        if n["id"].endswith("catDelete") and top <= n["center"][1] <= bottom:
            kill = n
    if kill is None:
        check("category delete button", False)
        return
    tap_node(kill)
    time.sleep(1.2)
    check("category delete confirmed", dialog_button(DELETE))
    time.sleep(1.5)
    shot("06-category-deleted")
    back_until_list()
    time.sleep(2)
    check("all notes are back after deleting the filtered category", on_screen("KeepMe"))
    shot("07-list-back-to-all")


def main():
    adb("wait-for-device")
    shell("settings put global window_animation_scale 0")
    shell("settings put global transition_animation_scale 0")
    shell("settings put global animator_duration_scale 0")
    print(adb("install", "-r", "-g", APK))
    shell("pm clear %s" % PKG)   # a first-run install, like his phone's empty state
    time.sleep(1)
    flow_delete_from_editor()
    category_flow()
    shot("08-final")

    failed = [r for r in results if not r[1]]
    print("\n%d checks, %d failed" % (len(results), len(failed)))
    with open(os.path.join(SHOTS, "%s-results.txt" % LABEL), "w") as f:
        for name, ok, detail in results:
            f.write("%s\t%s\t%s\n" % ("PASS" if ok else "FAIL", name, detail))
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
