#!/usr/bin/env python3
"""Emulator evidence capture for Pulp slice 1.

Runs on a booted Android emulator (GitHub Actions `evidence` job) and produces:
  - migration screenshots from a genuine Pulp 0.6 fixture (v1 DB + PLPA v1 ink payload)
  - fresh-install screenshots in Persian and English
  - a motion GIF recorded with `screenrecord` and converted with ffmpeg
  - metrics.json (cold start, open-to-first-page, RAM, APK sizes)
  - a11y.json (content descriptions on icon controls)
  - logcat.txt (crash check)

Usage: capture.py <debug-x86_64.apk> [release-arm64.apk]
"""
from __future__ import annotations

import base64
import json
import os
import re
import shutil
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
OUT = Path(os.environ.get("EVIDENCE_DIR", ROOT / "docs" / "evidence" / "slice-1"))
PKG = "dev.pumpkinlabs.pulp.debug"
ACTIVITY = f"{PKG}/dev.pumpkinlabs.pulp.MainActivity"
ADB = os.environ.get("ADB", "adb")


class EvidenceError(RuntimeError):
    pass


def adb(*args: str, timeout: int = 90, check: bool = True, binary: bool = False):
    cmd = [ADB, *args]
    proc = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=timeout)
    out = proc.stdout if binary else proc.stdout.decode("utf-8", "replace")
    err = proc.stderr.decode("utf-8", "replace")
    if check and proc.returncode != 0:
        raise EvidenceError(f"adb {' '.join(args)} failed ({proc.returncode}): {err.strip()}")
    return out


def shell(cmd: str, timeout: int = 90, check: bool = True) -> str:
    return adb("shell", cmd, timeout=timeout, check=check).strip()


def wait_boot(timeout: int = 300) -> None:
    adb("wait-for-device", timeout=timeout)
    deadline = time.time() + timeout
    while time.time() < deadline:
        if shell("getprop sys.boot_completed", check=False) == "1":
            break
        time.sleep(3)
    else:
        raise EvidenceError("emulator did not finish booting")
    shell("settings put global window_animation_scale 1.0")
    shell("settings put global transition_animation_scale 1.0")
    shell("settings put global animator_duration_scale 1.0")
    shell("settings put system screen_off_timeout 1800000")
    shell("svc power stayon true")
    shell("input keyevent 82", check=False)
    shell("wm dismiss-keyguard", check=False)
    # Freshly booted emulators are still busy starting system apps; let them settle so the
    # first launch does not race a system ANR dialog.
    time.sleep(20)
    shell("input keyevent 3", check=False)
    time.sleep(3)


def install(apk: Path) -> None:
    out = adb("install", "-r", str(apk), timeout=240)
    if "Success" not in out:
        raise EvidenceError(f"install failed: {out}")


def launch(extras: list[str] | None = None, wait: bool = False) -> str:
    cmd = ["am", "start"]
    if wait:
        cmd.append("-W")
    cmd += ["-n", ACTIVITY]
    if extras:
        cmd += extras
    return shell(" ".join(cmd))


def force_stop() -> None:
    shell(f"am force-stop {PKG}", check=False)


def clear_data() -> None:
    shell(f"pm clear {PKG}", check=False)


EVIDENCE_EXTRAS = ["--ez", "pulp.debug.pinChrome", "true"]


def screenshot(name: str, min_bytes: int = 8000) -> Path:
    data = adb("exec-out", "screencap", "-p", timeout=60, binary=True)
    if not data.startswith(b"\x89PNG"):
        raise EvidenceError(f"screenshot {name} is not a PNG ({len(data)} bytes)")
    if len(data) < min_bytes:
        raise EvidenceError(f"screenshot {name} is suspiciously small ({len(data)} bytes)")
    target = OUT / name
    target.write_bytes(data)
    print(f"screenshot: {name} ({len(data)} bytes)")
    return target


def dump_ui() -> ET.Element:
    last = ""
    for attempt in range(7):
        res = shell("uiautomator dump --compressed /sdcard/pulp_ui.xml", check=False)
        last = res
        if "dumped" in res.lower() or "xml" in res.lower():
            xml = adb("exec-out", "cat", "/sdcard/pulp_ui.xml", timeout=60, check=False)
            if xml.strip().startswith("<?xml"):
                try:
                    return ET.fromstring(xml)
                except ET.ParseError:
                    last = "invalid xml"
        time.sleep(1.0 + attempt * 0.5)
    raise EvidenceError(f"uiautomator dump failed: {last.strip()[:200]}")


def find_node(root: ET.Element, tag: str) -> ET.Element | None:
    for node in root.iter("node"):
        rid = node.attrib.get("resource-id", "")
        if rid == tag or rid.endswith(":id/" + tag):
            return node
    return None


def bounds_center(node: ET.Element) -> tuple[int, int]:
    m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.attrib.get("bounds", ""))
    if not m:
        raise EvidenceError(f"bad bounds on node {node.attrib.get('resource-id')}: {node.attrib.get('bounds')}")
    x1, y1, x2, y2 = map(int, m.groups())
    return (x1 + x2) // 2, (y1 + y2) // 2


def dismiss_system_dialog(root: ET.Element) -> bool:
    """Dismisses a system ANR dialog by tapping its Wait button; returns True if one was handled."""
    wait_btn = find_node(root, "aerr_wait")
    if wait_btn is None:
        return False
    title = find_node(root, "alertTitle")
    label = "".join(title.itertext()).strip() if title is not None else "system dialog"
    x, y = bounds_center(wait_btn)
    print(f"dismissing system dialog via Wait: {label}")
    shell(f"input tap {x} {y}")
    time.sleep(1.2)
    return True


def wait_for_tag(tag: str, timeout: float = 15.0) -> ET.Element:
    deadline = time.time() + timeout
    last_error = ""
    while time.time() < deadline:
        try:
            root = dump_ui()
        except EvidenceError as exc:
            last_error = str(exc)
            time.sleep(1.0)
            continue
        node = find_node(root, tag)
        if node is not None:
            return node
        if dismiss_system_dialog(root):
            continue
        time.sleep(0.6)
    try:
        root = dump_ui()
    except EvidenceError as exc:
        raise EvidenceError(f"tag '{tag}' not found within {timeout}s ({last_error or exc})")
    if dismiss_system_dialog(root):
        root = dump_ui()
        node = find_node(root, tag)
        if node is not None:
            return node
    ids = sorted({n.attrib.get("resource-id", "") for n in root.iter("node") if n.attrib.get("resource-id")})
    raise EvidenceError(f"tag '{tag}' not found within {timeout}s; visible ids: {ids}")


def tap_tag(tag: str, timeout: float = 15.0, settle: float = 0.0) -> None:
    node = wait_for_tag(tag, timeout)
    x, y = bounds_center(node)
    shell(f"input tap {x} {y}")
    print(f"tap: {tag} at ({x},{y})")
    if settle > 0:
        time.sleep(settle)


def has_tag(tag: str) -> bool:
    try:
        return find_node(dump_ui(), tag) is not None
    except EvidenceError:
        return False


def tap_xy(x: int, y: int) -> None:
    shell(f"input tap {x} {y}")


def tap_text(text: str, timeout: float = 10.0, settle: float = 0.0) -> None:
    """Taps the first node whose text or content description matches (popups have no resource ids)."""
    deadline = time.time() + timeout
    while time.time() < deadline:
        root = dump_ui()
        for node in root.iter("node"):
            label = (node.attrib.get("text") or "").strip()
            desc = (node.attrib.get("content-desc") or "").strip()
            if label == text or desc == text or (text in label) or (text in desc):
                x, y = bounds_center(node)
                shell(f"input tap {x} {y}")
                print(f"tap text: {text} at ({x},{y})")
                if settle > 0:
                    time.sleep(settle)
                return
        time.sleep(0.5)
    raise EvidenceError(f"text '{text}' not found within {timeout}s")


def tap_desc(text: str, timeout: float = 10.0, settle: float = 0.0) -> None:
    """Taps the first node whose content description matches; ignores plain text nodes."""
    deadline = time.time() + timeout
    while time.time() < deadline:
        root = dump_ui()
        for node in root.iter("node"):
            desc = (node.attrib.get("content-desc") or "").strip()
            if desc == text or desc.startswith(text):
                x, y = bounds_center(node)
                shell(f"input tap {x} {y}")
                print(f"tap desc: {text} at ({x},{y})")
                if settle > 0:
                    time.sleep(settle)
                return
        time.sleep(0.5)
    raise EvidenceError(f"content description '{text}' not found within {timeout}s")


def swipe(x1: int, y1: int, x2: int, y2: int, duration_ms: int = 300, settle: float = 0.0) -> None:
    shell(f"input swipe {x1} {y1} {x2} {y2} {duration_ms}")
    if settle > 0:
        time.sleep(settle)


def type_text(text: str) -> None:
    shell(f"input text {text}")


def screen_size() -> tuple[int, int]:
    out = shell("wm size")
    m = re.search(r"(\d+)x(\d+)", out)
    if not m:
        return 1080, 2400
    return int(m.group(1)), int(m.group(2))


def push_bytes_as_pkg(remote_rel: str, data: bytes) -> None:
    """Writes bytes into the debug app's private storage via run-as (base64, chunked)."""
    b64 = base64.b64encode(data).decode("ascii")
    tmp = remote_rel + ".b64"
    shell(f"run-as {PKG} sh -c 'rm -f {tmp}'", check=False)
    for i in range(0, len(b64), 2000):
        chunk = b64[i : i + 2000]
        shell(f"run-as {PKG} sh -c 'echo -n {chunk} >> {tmp}'")
    shell(f"run-as {PKG} sh -c 'base64 -d {tmp} > {remote_rel} && rm -f {tmp}'")


def push_legacy_fixture() -> None:
    fixture = ROOT / "build" / "legacy-fixture"
    if not (fixture / "pulp.db").exists():
        subprocess.run([sys.executable, str(ROOT / "tools" / "evidence" / "seed_legacy.py"), str(fixture)], check=True)
    shell(f"run-as {PKG} mkdir -p databases files/library files/covers files/annotations")
    push_bytes_as_pkg("databases/pulp.db", (fixture / "pulp.db").read_bytes())
    for path in sorted((fixture / "files").rglob("*")):
        if path.is_file():
            rel = "files/" + str(path.relative_to(fixture / "files"))
            parent = str(Path(rel).parent)
            shell(f"run-as {PKG} mkdir -p {parent}")
            push_bytes_as_pkg(rel, path.read_bytes())
    print("legacy fixture pushed into app private storage")


FRAMES_DIR = OUT / "_frames"
_frame_index = 0


def frame(name: str) -> None:
    """Captures a still during the tour (fallback source for the GIF if screenrecord fails)."""
    global _frame_index
    FRAMES_DIR.mkdir(parents=True, exist_ok=True)
    _frame_index += 1
    data = adb("exec-out", "screencap", "-p", timeout=60, binary=True)
    if data.startswith(b"\x89PNG"):
        (FRAMES_DIR / f"{_frame_index:02d}_{name}.png").write_bytes(data)


def start_recording() -> subprocess.Popen:
    shell("rm -f /sdcard/pulp_tour.mp4", check=False)
    proc = subprocess.Popen(
        [ADB, "shell", "screenrecord", "--bit-rate", "4M", "--time-limit", "240", "/sdcard/pulp_tour.mp4"],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )
    time.sleep(1.5)
    return proc


def stop_recording(proc: subprocess.Popen, gif_name: str) -> None:
    shell("pkill -2 screenrecord", check=False)
    try:
        proc.wait(timeout=20)
    except subprocess.TimeoutExpired:
        proc.kill()
    time.sleep(1.0)
    mp4 = OUT / "slice1_tour.mp4"
    adb("pull", "/sdcard/pulp_tour.mp4", str(mp4), timeout=120, check=False)
    ffmpeg = shutil.which("ffmpeg")
    if not ffmpeg:
        raise EvidenceError("ffmpeg is required to build the motion GIF")
    gif = OUT / gif_name
    from_video = False
    if mp4.exists() and mp4.stat().st_size >= 50_000:
        made = subprocess.run(
            [
                ffmpeg, "-y", "-i", str(mp4), "-filter_complex",
                "[0:v] fps=8,scale=440:-1:flags=lanczos,split[s0][s1];[s0]palettegen=max_colors=96[p];[s1][p]paletteuse=dither=bayer:bayer_scale=4",
                "-loop", "0", str(gif),
            ],
            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
        )
        from_video = made.returncode == 0 and gif.exists() and gif.stat().st_size >= 20_000
        if from_video:
            print(f"gif from screenrecord: {gif_name} ({gif.stat().st_size} bytes)")
    if not from_video:
        gif.unlink(missing_ok=True)
        print("WARNING: screenrecord produced no usable video; building GIF from captured frames")
        frames = sorted(FRAMES_DIR.glob("*.png")) if FRAMES_DIR.exists() else []
        if len(frames) < 4:
            raise EvidenceError("neither screenrecord nor frame capture produced usable GIF input")
        subprocess.run(
            [
                ffmpeg, "-y", "-framerate", "2", "-pattern_type", "glob", "-i", str(FRAMES_DIR / "*.png"),
                "-vf", "scale=440:-1:flags=lanczos,split[s0][s1];[s0]palettegen=max_colors=96[p];[s1][p]paletteuse=dither=bayer:bayer_scale=4",
                "-loop", "0", str(gif),
            ],
            check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
        )
        print(f"gif from frames: {gif_name} ({gif.stat().st_size} bytes)")
    mp4.unlink(missing_ok=True)
    shutil.rmtree(FRAMES_DIR, ignore_errors=True)


def ensure_chrome() -> None:
    """The reader hides its floating chrome after a few seconds; tap the centre to bring it back."""
    if not has_tag("palette_button"):
        w, h = screen_size()
        tap_xy(w // 2, int(h * 0.5))
        time.sleep(0.9)
    wait_for_tag("palette_button", timeout=8)


def tap_top(tag: str, settle: float = 0.0) -> None:
    ensure_chrome()
    tap_tag(tag, settle=settle)


def dump_logcat(name: str, lines: int = 800) -> str:
    text = adb("logcat", "-d", "-t", str(lines), timeout=90, check=False)
    (OUT / name).write_text(text)
    return text


def timing_lines(tag: str, name: str) -> str:
    text = adb("logcat", "-d", "-s", tag, timeout=60, check=False)
    (OUT / name).write_text(text)
    return text


def assert_no_crash(log_text: str) -> None:
    for line in log_text.splitlines():
        if "FATAL EXCEPTION" in line or "AndroidRuntime: Process: " + PKG in line:
            raise EvidenceError(f"crash detected in logcat: {line}")


def migration_phase() -> None:
    print("=== migration phase (Pulp 0.6 fixture) ===")
    install(APK_PATH)
    force_stop()
    clear_data()
    push_legacy_fixture()
    launch(["--es", "pulp.debug.lang", "fa", *EVIDENCE_EXTRAS])
    time.sleep(5.0)
    wait_for_tag("continue_card", timeout=45)
    screenshot("migration_library_fa.png")
    tap_tag("continue_card")
    time.sleep(3.5)
    wait_for_tag("reader_root", timeout=20)
    screenshot("migration_reader_fa.png")
    log = dump_logcat("logcat_migration.txt")
    assert_no_crash(log)
    timing = adb("logcat", "-d", "-s", "PulpOpen", timeout=60, check=False)
    if "open_to_first_page_ms" not in timing:
        raise EvidenceError(f"PulpOpen timing missing in migration logcat: {timing.strip()[-300:]}")
    tap_top("reader_back", settle=1.2)


def fresh_tour() -> None:
    print("=== fresh-install tour (fa) ===")
    force_stop()
    clear_data()
    launch(["--ez", "pulp.debug.seed", "true", "--es", "pulp.debug.lang", "fa", *EVIDENCE_EXTRAS])
    time.sleep(5.0)
    wait_for_tag("continue_card", timeout=45)
    screenshot("library_fa.png")

    tap_tag("view_toggle", settle=1.2)
    screenshot("library_list_fa.png")
    tap_tag("view_toggle", settle=1.0)

    tap_tag("search_field", settle=0.5)
    type_text("pulp")
    time.sleep(0.5)
    shell("input keyevent 4")
    time.sleep(0.8)
    screenshot("library_search_fa.png")
    tap_tag("search_clear", settle=0.9)

    w, h = screen_size()
    proc = start_recording()
    time.sleep(0.8)
    # live language switch EN → FA (mirrors the layout)
    frame("library_start")
    tap_tag("language_toggle", settle=1.3)
    frame("library_english")
    tap_tag("language_toggle", settle=1.1)
    frame("library_fa")
    # live search
    tap_tag("search_field", settle=0.5)
    type_text("art")
    time.sleep(0.9)
    shell("input keyevent 4")
    time.sleep(0.5)
    frame("search")
    tap_tag("search_clear", settle=0.9)
    # open the book (shared element) and turn a page
    tap_tag("continue_card")
    time.sleep(2.6)
    frame("reader_open")
    swipe(int(w * 0.18), int(h * 0.52), int(w * 0.86), int(h * 0.52), 320, settle=1.4)
    frame("page_turned")
    # palette: night theme + sepia filter, capture, then back to paper + normal
    tap_top("palette_button", settle=1.1)
    frame("palette")
    tap_tag("theme_NIGHT", settle=1.2)
    frame("night_theme")
    tap_tag("filter_SEPIA", settle=1.1)
    screenshot("reader_palette_fa.png")
    tap_tag("theme_PAPER", settle=1.0)
    tap_tag("filter_NORMAL", settle=0.8)
    tap_tag("palette_button", settle=0.8)
    # pen: draw two strokes, capture, finish
    tap_top("pen_button", settle=1.1)
    frame("pen_dock")
    swipe(int(w * 0.28), int(h * 0.40), int(w * 0.72), int(h * 0.45), 450, settle=0.4)
    swipe(int(w * 0.72), int(h * 0.45), int(w * 0.58), int(h * 0.60), 450, settle=0.6)
    screenshot("reader_pen_fa.png")
    tap_tag("pen_done", settle=0.7)
    tap_top("bookmark_button", settle=0.9)
    tap_top("reader_back", settle=1.6)
    frame("library_after")
    stop_recording(proc, "slice1_tour.gif")
    dump_logcat("logcat_tour.txt")


def stage3_tools_phase() -> None:
    print("=== stage 3 tools, notes and zoom phase (fa) ===")
    tap_tag("continue_card")
    time.sleep(2.8)
    wait_for_tag("reader_root", timeout=20)
    ensure_chrome()
    w, h = screen_size()
    # zoom controls: zoom in twice, reset, fit width, back to 1x
    tap_tag("zoom_in", settle=0.9)
    tap_tag("zoom_in", settle=0.9)
    screenshot("reader_zoom_fa.png")
    tap_tag("zoom_reset", settle=1.1)
    tap_tag("zoom_reset", settle=1.2)
    screenshot("reader_fit_width_fa.png")
    tap_tag("zoom_reset", settle=1.0)
    # continuous scroll mode
    tap_tag("mode_button", settle=1.4)
    screenshot("reader_continuous_fa.png")
    tap_tag("mode_button", settle=1.4)
    # tools: brush pen with colour + thickness, pencil, highlighter, shapes, note, eraser, select
    proc = start_recording()
    time.sleep(0.6)
    tap_top("pen_button", settle=1.0)
    tap_tag("pen_style_BRUSH", settle=0.6)
    tap_tag("pen_color_2", settle=0.5)
    tap_tag("pen_width_2", settle=0.5)
    swipe(int(w * 0.26), int(h * 0.36), int(w * 0.70), int(h * 0.40), 520, settle=0.5)
    frame("pen_brush")
    screenshot("reader_pen_styles_fa.png")
    tap_tag("pen_style_PENCIL", settle=0.5)
    swipe(int(w * 0.26), int(h * 0.46), int(w * 0.62), int(h * 0.50), 480, settle=0.5)
    tap_tag("tool_highlighter", settle=0.7)
    tap_tag("pen_color_5", settle=0.4)
    tap_tag("pen_width_1", settle=0.4)
    swipe(int(w * 0.22), int(h * 0.56), int(w * 0.78), int(h * 0.56), 600, settle=0.6)
    screenshot("reader_highlighter_fa.png")
    tap_tag("tool_shapes", settle=0.7)
    tap_tag("shape_ARROW", settle=0.5)
    swipe(int(w * 0.30), int(h * 0.64), int(w * 0.66), int(h * 0.68), 500, settle=0.5)
    tap_tag("shape_ELLIPSE", settle=0.5)
    swipe(int(w * 0.44), int(h * 0.30), int(w * 0.68), int(h * 0.40), 500, settle=0.6)
    screenshot("reader_shapes_fa.png")
    tap_tag("tool_text", settle=0.7)
    shell(f"input tap {int(w * 0.5)} {int(h * 0.72)}")
    wait_for_tag("note_dialog", timeout=8)
    time.sleep(0.5)
    type_text("Pulp%spage%snote")
    time.sleep(0.6)
    tap_tag("note_save", settle=1.0)
    screenshot("reader_note_fa.png")
    tap_tag("tool_eraser", settle=0.7)
    swipe(int(w * 0.30), int(h * 0.56), int(w * 0.52), int(h * 0.56), 600, settle=0.8)
    screenshot("reader_eraser_fa.png")
    tap_tag("tool_select", settle=0.8)
    selected = False
    for frac in (0.48, 0.40, 0.56, 0.34):
        x = int(w * frac)
        y = int(h * (0.36 + (frac - 0.26) / 0.44 * 0.04))
        shell(f"input tap {x} {y}")
        time.sleep(0.8)
        if has_tag("selection_bar"):
            selected = True
            break
    if selected:
        frame("selection")
        screenshot("reader_selection_fa.png")
        tap_tag("selection_color_4", settle=0.6)
        swipe(int(w * 0.48), int(h * 0.38), int(w * 0.48), int(h * 0.30), 450, settle=0.8)
        screenshot("reader_selection_moved_fa.png")
        tap_tag("selection_close", settle=0.6)
    else:
        screenshot("reader_selection_fa.png")
        print("WARNING: selection tap missed every candidate point")
    # contents / thumbnails / bookmarks panels and page jump
    tap_tag("contents_button", settle=1.4)
    wait_for_tag("reader_panel", timeout=8)
    screenshot("reader_outline_fa.png")
    tap_tag("panel_thumbs", settle=1.8)
    screenshot("reader_thumbnails_fa.png")
    tap_tag("panel_bookmarks", settle=1.0)
    screenshot("reader_bookmarks_fa.png")
    tap_tag("panel_close", settle=0.8)
    tap_tag("page_jump", settle=0.9)
    wait_for_tag("page_jump_dialog", timeout=8)
    type_text("4")
    time.sleep(0.6)
    screenshot("reader_page_jump_fa.png")
    tap_tag("page_jump_go", settle=1.5)
    frame("page_jump")
    # overflow menu: keep awake, dim overlay, rotation lock
    tap_top("more_button", settle=0.9)
    screenshot("reader_menu_fa.png")
    tap_text("روشن ماندن صفحه", settle=0.8)
    tap_top("more_button", settle=0.8)
    tap_text("کم‌نور کردن صفحه", settle=0.9)
    screenshot("reader_dim_fa.png")
    tap_top("more_button", settle=0.8)
    tap_text("کم‌نور کردن صفحه", settle=0.7)
    tap_top("more_button", settle=0.8)
    tap_text("قفل چرخش", settle=0.8)
    tap_top("more_button", settle=0.8)
    tap_text("قفل چرخش", settle=0.7)
    tap_top("more_button", settle=0.8)
    tap_text("چرخش صفحه", settle=1.2)
    screenshot("reader_rotated_fa.png")
    for _ in range(3):
        tap_top("more_button", settle=0.7)
        tap_text("چرخش صفحه", settle=0.8)
    stop_recording(proc, "stage3_tools.gif")
    dump_logcat("logcat_tools.txt")
    tap_top("reader_back", settle=1.5)


def _reset_continue_to_pdf() -> None:
    _search_library("The Art of Reading")
    tap_desc("The Art of Reading", settle=2.2)
    wait_for_tag("reader_root", timeout=20)
    time.sleep(0.6)
    tap_top("reader_back", settle=1.4)
    if has_tag("search_clear"):
        tap_tag("search_clear", settle=0.8)


def _search_library(query: str) -> None:
    if has_tag("search_clear"):
        tap_tag("search_clear", settle=0.6)
    tap_tag("search_field", settle=0.5)
    type_text(query.replace(" ", "%s"))
    time.sleep(0.8)
    shell("input keyevent 4")
    time.sleep(0.8)


def stage4_reflow_phase() -> None:
    print("=== stage 4 reflow formats phase (fa) ===")
    wait_for_tag("library_root", timeout=20)
    _search_library("Reflow")
    screenshot("library_reflow_fa.png")
    proc = start_recording()
    time.sleep(0.8)
    _search_library("Reflow Book")
    tap_desc("Reflow Book", settle=2.2)
    wait_for_tag("reflow_root", timeout=20)
    time.sleep(1.0)
    frame("reflow_epub")
    screenshot("reflow_epub_fa.png")
    w, h = screen_size()
    swipe(int(w * 0.5), int(h * 0.74), int(w * 0.5), int(h * 0.28), 420, settle=1.0)
    frame("reflow_scroll")
    screenshot("reflow_epub_image_fa.png")
    swipe(int(w * 0.5), int(h * 0.74), int(w * 0.5), int(h * 0.28), 420, settle=1.0)
    tap_tag("reflow_toc_button", settle=1.0)
    wait_for_tag("reflow_toc_panel", timeout=8)
    screenshot("reflow_toc_fa.png")
    tap_tag("reflow_toc_item_1", settle=1.8)
    frame("reflow_chapter_two")
    screenshot("reflow_chapter_persian_fa.png")
    tap_tag("reflow_type_button", settle=1.0)
    wait_for_tag("reflow_type_panel", timeout=8)
    screenshot("reflow_type_panel_fa.png")
    tap_tag("reflow_theme_NIGHT", settle=1.0)
    tap_tag("reflow_font_SANS", settle=0.7)
    tap_tag("reflow_font_larger", settle=0.7)
    tap_tag("reflow_font_larger", settle=0.7)
    screenshot("reflow_night_font_fa.png")
    tap_tag("reflow_type_close", settle=0.9)
    frame("reflow_night")
    screenshot("reflow_night_reading_fa.png")
    tap_tag("reflow_type_button", settle=0.9)
    tap_tag("reflow_theme_PAPER", settle=0.9)
    tap_tag("reflow_font_SERIF", settle=0.6)
    tap_tag("reflow_font_reset", settle=0.7)
    tap_tag("reflow_type_close", settle=0.9)
    tap_tag("reflow_bookmark", settle=0.8)
    screenshot("reflow_bookmarked_fa.png")
    tap_tag("reflow_prev_chapter", settle=1.4)
    frame("reflow_prev")
    tap_tag("reflow_back", settle=1.5)
    stop_recording(proc, "stage4_reflow.gif")
    for query, shot in (
        ("Reflow Fiction", "reflow_fb2_fa.png"),
        ("Reflow Markdown", "reflow_markdown_fa.png"),
        ("Reflow Letter", "reflow_rtf_fa.png"),
        ("Reflow Plain", "reflow_plain_fa.png"),
    ):
        _search_library(query)
        tap_desc("Reflow Markdown Notes" if query == "Reflow Markdown" else query, settle=2.0)
        wait_for_tag("reflow_root", timeout=20)
        time.sleep(0.8)
        screenshot(shot)
        tap_tag("reflow_back", settle=1.4)
    if has_tag("search_clear"):
        tap_tag("search_clear", settle=0.8)
    # Point "continue reading" back at the PDF so later phases open the paged reader.
    _reset_continue_to_pdf()
    log = dump_logcat("logcat_reflow.txt")
    assert_no_crash(log)
    timing = timing_lines("PulpReflow", "reflow_timing.txt")
    if "reflow_open" not in timing:
        raise EvidenceError(f"reflow_open timing missing: {timing.strip()[-200:]}")


def stage5_office_phase() -> None:
    print("=== stage 5 office documents phase (fa) ===")
    wait_for_tag("library_root", timeout=20)
    _search_library("Office")
    screenshot("library_office_fa.png")
    w, h = screen_size()
    _search_library("Office Report")
    tap_desc("Office Report", settle=2.2)
    wait_for_tag("reflow_root", timeout=20)
    time.sleep(0.8)
    screenshot("office_docx_fa.png")
    swipe(int(w * 0.5), int(h * 0.74), int(w * 0.5), int(h * 0.30), 420, settle=0.8)
    screenshot("office_docx_table_fa.png")
    tap_tag("reflow_back", settle=1.4)
    _search_library("Office Notes")
    tap_desc("Office Notes", settle=2.0)
    wait_for_tag("reflow_root", timeout=20)
    time.sleep(0.8)
    screenshot("office_odt_fa.png")
    tap_tag("reflow_back", settle=1.4)
    _search_library("Office Budget")
    tap_desc("Office Budget", settle=2.2)
    wait_for_tag("sheet_root", timeout=20)
    time.sleep(0.8)
    screenshot("office_xlsx_fa.png")
    swipe(int(w * 0.5), int(h * 0.72), int(w * 0.5), int(h * 0.34), 420, settle=0.8)
    screenshot("office_xlsx_scrolled_fa.png")
    tap_tag("sheet_tab_1", settle=1.2)
    screenshot("office_xlsx_sheet2_fa.png")
    tap_tag("sheet_back", settle=1.4)
    _search_library("Office Stats")
    tap_desc("Office Stats", settle=2.0)
    wait_for_tag("sheet_root", timeout=20)
    time.sleep(0.8)
    screenshot("office_ods_fa.png")
    tap_tag("sheet_back", settle=1.4)
    _search_library("Office Data")
    tap_desc("Office Data", settle=2.0)
    wait_for_tag("sheet_root", timeout=20)
    time.sleep(0.8)
    screenshot("office_csv_fa.png")
    tap_tag("sheet_back", settle=1.4)
    _search_library("Office Tsv")
    tap_desc("Office Tsv", settle=2.0)
    wait_for_tag("sheet_root", timeout=20)
    time.sleep(0.8)
    screenshot("office_tsv_fa.png")
    tap_tag("sheet_back", settle=1.4)
    _search_library("Office Deck")
    tap_desc("Office Deck", settle=2.2)
    wait_for_tag("slides_root", timeout=20)
    time.sleep(0.8)
    screenshot("office_pptx_fa.png")
    tap_tag("slides_next", settle=1.4)
    screenshot("office_pptx_slide2_fa.png")
    tap_tag("slides_back", settle=1.4)
    _search_library("Office Slides")
    tap_desc("Office Slides", settle=2.0)
    wait_for_tag("slides_root", timeout=20)
    time.sleep(0.8)
    screenshot("office_odp_fa.png")
    tap_tag("slides_back", settle=1.4)
    if has_tag("search_clear"):
        tap_tag("search_clear", settle=0.8)
    _reset_continue_to_pdf()
    log = dump_logcat("logcat_office.txt")
    assert_no_crash(log)
    timing = timing_lines("PulpOffice", "office_timing.txt")
    if "sheet_open" not in timing or "slides_open" not in timing:
        raise EvidenceError(f"office timing missing: {timing.strip()[-200:]}")


def stage6_media_phase() -> None:
    print("=== stage 6 images, comics and archives phase (fa) ===")
    wait_for_tag("library_root", timeout=20)
    _search_library("Image")
    screenshot("library_media_fa.png")
    _search_library("Image Photo")
    tap_desc("Image Photo", settle=2.2)
    wait_for_tag("image_root", timeout=20)
    time.sleep(0.9)
    screenshot("image_viewer_fa.png")
    tap_tag("image_zoom_in", settle=0.8)
    screenshot("image_zoomed_fa.png")
    tap_tag("image_back", settle=1.4)
    _search_library("Image Animation")
    tap_desc("Image Animation", settle=2.4)
    wait_for_tag("image_root", timeout=20)
    time.sleep(1.2)
    screenshot("image_animated_fa.png")
    tap_tag("image_back", settle=1.4)
    _search_library("Image Banner")
    tap_desc("Image Banner", settle=2.2)
    wait_for_tag("image_root", timeout=20)
    time.sleep(0.9)
    screenshot("image_bmp_fa.png")
    tap_tag("image_back", settle=1.4)
    _search_library("Comic Mini")
    screenshot("library_comic_fa.png")
    tap_desc("Comic Mini", settle=2.4)
    wait_for_tag("comic_root", timeout=20)
    time.sleep(1.1)
    screenshot("comic_fa.png")
    tap_tag("comic_next", settle=1.5)
    screenshot("comic_page2_fa.png")
    tap_tag("comic_rtl", settle=1.0)
    screenshot("comic_rtl_fa.png")
    tap_tag("comic_back", settle=1.4)
    _search_library("Comic Rar")
    tap_desc("Comic Rar", settle=2.4)
    wait_for_tag("comic_root", timeout=20)
    time.sleep(1.1)
    screenshot("comic_cbr_fa.png")
    tap_tag("comic_back", settle=1.4)
    _search_library("Archive Pack")
    tap_desc("Archive Pack", settle=2.2)
    wait_for_tag("archive_root", timeout=20)
    time.sleep(0.9)
    screenshot("archive_zip_fa.png")
    tap_tag("archive_row_0", settle=1.1)
    screenshot("archive_folder_fa.png")
    tap_tag("archive_row_0", settle=2.6)
    wait_for_tag("reader_root", timeout=20)
    time.sleep(0.9)
    screenshot("archive_inner_pdf_fa.png")
    tap_tag("reader_back", settle=1.6)
    _search_library("Archive Pack")
    tap_desc("Archive Pack", settle=2.2)
    wait_for_tag("archive_root", timeout=20)
    time.sleep(0.9)
    tap_tag("archive_row_2", settle=2.6)
    wait_for_tag("reflow_root", timeout=20)
    time.sleep(0.9)
    screenshot("archive_inner_md_fa.png")
    tap_tag("reflow_back", settle=1.5)
    _search_library("Archive Notes")
    tap_desc("Archive Notes", settle=2.2)
    wait_for_tag("archive_root", timeout=20)
    time.sleep(0.9)
    screenshot("archive_tar_fa.png")
    tap_tag("archive_back", settle=1.4)
    if has_tag("search_clear"):
        tap_tag("search_clear", settle=0.8)
    _reset_continue_to_pdf()
    log = dump_logcat("logcat_media.txt")
    assert_no_crash(log)
    timing = timing_lines("PulpMedia", "media_timing.txt")
    if "image_open" not in timing or "comic_open" not in timing or "archive_open" not in timing:
        raise EvidenceError(f"media timing missing: {timing.strip()[-200:]}")


def stage7_media_phase() -> None:
    print("=== stage 7 media, subtitles and code phase (fa) ===")
    wait_for_tag("library_root", timeout=20)
    adb("logcat", "-c", check=False)
    _search_library("Media Tone")
    screenshot("library_media_audio_fa.png")
    tap_desc("Media Tone", settle=2.8)
    wait_for_tag("media_root", timeout=20)
    time.sleep(1.2)
    screenshot("media_audio_fa.png")
    tap_tag("media_play", settle=1.6)
    screenshot("media_playing_fa.png")
    tap_tag("media_play", settle=0.8)
    tap_tag("media_bookmark", settle=1.0)
    screenshot("media_bookmark_fa.png")
    tap_tag("media_back", settle=1.4)
    _search_library("Subtitle Demo")
    tap_desc("Subtitle Demo", settle=2.2)
    wait_for_tag("subtitle_root", timeout=20)
    time.sleep(1.0)
    screenshot("subtitle_vtt_fa.png")
    tap_tag("subtitle_back", settle=1.4)
    _search_library("Sidecar Media Tone")
    tap_desc("Sidecar Media Tone", settle=2.2)
    wait_for_tag("subtitle_root", timeout=20)
    time.sleep(1.0)
    screenshot("subtitle_srt_fa.png")
    tap_tag("subtitle_back", settle=1.4)
    _search_library("Code Sample")
    screenshot("library_code_fa.png")
    tap_desc("Code Sample", settle=2.4)
    wait_for_tag("code_root", timeout=20)
    time.sleep(1.0)
    screenshot("code_json_fa.png")
    tap_tag("code_tree", settle=1.2)
    screenshot("code_json_tree_fa.png")
    tap_tag("code_back", settle=1.4)
    _search_library("Code Demo")
    tap_desc("Code Demo", settle=2.4)
    wait_for_tag("code_root", timeout=20)
    time.sleep(1.0)
    screenshot("code_kotlin_fa.png")
    tap_tag("code_back", settle=1.4)
    if has_tag("search_clear"):
        tap_tag("search_clear", settle=0.8)
    _reset_continue_to_pdf()
    log = dump_logcat("logcat_media_stage7.txt")
    assert_no_crash(log)
    timing = timing_lines("PulpMedia", "stage7_timing.txt")
    if "media_open" not in timing or "subtitle_open" not in timing or "code_open" not in timing:
        raise EvidenceError(f"stage 7 timing missing: {timing.strip()[-200:]}")


def stage8_search_phase() -> None:
    print("=== stage 8 full-text search phase (fa) ===")
    wait_for_tag("library_root", timeout=20)
    _search_library("originals")
    time.sleep(2.6)
    screenshot("library_text_search_fa.png")
    tap_tag("text_hit_0", settle=2.8)
    wait_for_tag("reflow_root", timeout=20)
    time.sleep(0.9)
    screenshot("text_hit_open_fa.png")
    tap_tag("reflow_back", settle=1.4)
    if has_tag("search_clear"):
        tap_tag("search_clear", settle=0.8)
    _search_library("The Art of Reading")
    tap_desc("The Art of Reading", settle=2.6)
    wait_for_tag("reader_root", timeout=20)
    time.sleep(0.9)
    tap_top("search_button", settle=1.0)
    wait_for_tag("search_input", timeout=10)
    type_text("reading")
    time.sleep(2.0)
    screenshot("reader_search_fa.png")
    tap_tag("search_result_0", settle=1.6)
    screenshot("reader_search_hit_fa.png")
    shell("input swipe 540 960 540 960 900")
    time.sleep(1.4)
    screenshot("reader_selection_fa.png")
    if has_tag("text_selection_close"):
        tap_tag("text_selection_close", settle=0.8)
    tap_top("reader_back", settle=1.4)
    if has_tag("search_clear"):
        tap_tag("search_clear", settle=0.8)
    _reset_continue_to_pdf()
    log = dump_logcat("logcat_search.txt")
    assert_no_crash(log)
    timing = timing_lines("PulpSearch", "search_timing.txt")
    if "text_search" not in timing or "doc_search" not in timing:
        raise EvidenceError(f"search timing missing: {timing.strip()[-200:]}")


def stage9_study_phase() -> None:
    print("=== stage 9 study tools phase (fa) ===")
    wait_for_tag("library_root", timeout=20)
    tap_tag("study_button", settle=2.0)
    wait_for_tag("study_root", timeout=20)
    time.sleep(0.9)
    tap_tag("study_add_card", settle=0.9)
    wait_for_tag("study_card_front_input", timeout=10)
    type_text("What%scraft%skeeps%sthe%spage%salive?")
    tap_tag("study_card_back_input", settle=0.5)
    type_text("Annotation")
    time.sleep(0.5)
    tap_tag("study_card_save", settle=1.2)
    screenshot("study_cards_fa.png")
    tap_tag("study_review_start", settle=1.2)
    screenshot("study_review_front_fa.png")
    tap_tag("study_reveal", settle=0.9)
    screenshot("study_review_back_fa.png")
    tap_tag("study_rate_good", settle=1.2)
    tap_tag("study_tab_notes", settle=0.9)
    tap_tag("study_add_note", settle=0.9)
    wait_for_tag("study_note_title_input", timeout=10)
    type_text("Reading%snotes")
    tap_tag("study_note_body_input", settle=0.5)
    type_text("Keep%sshort%snotes%sper%spage")
    time.sleep(0.5)
    tap_tag("study_note_save", settle=1.2)
    screenshot("study_notes_fa.png")
    tap_tag("study_tab_stats", settle=0.9)
    screenshot("study_stats_fa.png")
    tap_tag("study_tab_export", settle=0.9)
    screenshot("study_export_fa.png")
    tap_tag("study_back", settle=1.4)
    _reset_continue_to_pdf()
    log = dump_logcat("logcat_study.txt")
    assert_no_crash(log)


def _wait_studio_done(timeout: float = 45.0) -> None:
    time.sleep(0.7)
    wait_for_tag("studio_share", timeout=timeout)
    time.sleep(0.5)


def _studio_open_from_reader() -> None:
    tap_top("more_button", settle=1.0)
    tap_text("استودیو", settle=2.4)
    wait_for_tag("studio_root", timeout=20)
    time.sleep(1.0)


def stage10_studio_phase() -> None:
    print("=== stage 10 studio phase (fa) ===")
    wait_for_tag("library_root", timeout=20)
    _search_library("The Art of Reading")
    tap_desc("The Art of Reading", settle=2.6)
    wait_for_tag("reader_root", timeout=20)
    time.sleep(0.9)
    _studio_open_from_reader()
    wait_for_tag("studio_page_0", timeout=15)
    time.sleep(1.6)
    screenshot("studio_pages_fa.png")
    tap_tag("studio_page_0", settle=0.6)
    tap_tag("studio_rotate_right", settle=0.8)
    tap_tag("studio_page_1", settle=0.5)
    tap_tag("studio_duplicate", settle=0.8)
    tap_tag("studio_add_blank", settle=0.9)
    time.sleep(0.8)
    screenshot("studio_pages_edited_fa.png")
    tap_tag("studio_save", settle=0.4)
    _wait_studio_done(45)
    screenshot("studio_pages_saved_fa.png")
    # metadata
    tap_tag("studio_tab_doc", settle=0.9)
    screenshot("studio_metadata_fa.png")
    tap_tag("studio_meta_title", settle=0.6)
    shell("input keyevent 123")
    type_text("%sStudio")
    time.sleep(0.6)
    shell("input keyevent 4")
    time.sleep(0.7)
    tap_tag("studio_meta_save", settle=0.4)
    _wait_studio_done(45)
    screenshot("studio_metadata_saved_fa.png")
    # encryption
    tap_tag("studio_pwd_user", settle=0.6)
    type_text("pulp1234")
    time.sleep(0.5)
    shell("input keyevent 4")
    time.sleep(0.7)
    tap_tag("studio_encrypt_save", settle=0.4)
    _wait_studio_done(45)
    # exports and compression
    tap_tag("studio_tab_export", settle=0.9)
    screenshot("studio_export_fa.png")
    tap_tag("studio_flatten_save", settle=0.4)
    _wait_studio_done(45)
    tap_tag("studio_compress_save", settle=0.4)
    _wait_studio_done(90)
    wait_for_tag("studio_compress_result", timeout=20)
    screenshot("studio_compress_done_fa.png")
    # redaction
    tap_tag("studio_tab_redact", settle=1.2)
    wait_for_tag("studio_redact_preview", timeout=15)
    time.sleep(1.6)
    tap_tag("redact_next", settle=2.2)
    time.sleep(1.2)
    node = wait_for_tag("studio_redact_preview", timeout=10)
    m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.attrib.get("bounds", ""))
    if not m:
        raise EvidenceError("redact preview bounds missing")
    left, top, right, bottom = map(int, m.groups())
    x1 = left + int((right - left) * 0.12)
    x2 = left + int((right - left) * 0.88)
    y1 = top + int((bottom - top) * 0.12)
    y2 = top + int((bottom - top) * 0.34)
    shell(f"input swipe {x1} {y1} {x2} {y2} 700")
    time.sleep(0.9)
    screenshot("studio_redact_fa.png")
    tap_tag("redact_export", settle=0.4)
    _wait_studio_done(60)
    wait_for_tag("redact_result", timeout=20)
    screenshot("studio_redact_done_fa.png")
    # forms tab (empty for this PDF)
    tap_tag("studio_tab_forms", settle=1.8)
    screenshot("studio_forms_empty_fa.png")
    tap_tag("studio_back", settle=1.4)
    tap_top("reader_back", settle=1.4)
    if has_tag("search_clear"):
        tap_tag("search_clear", settle=0.8)
    # form filling on the Form Intake sample
    _search_library("Form Intake")
    tap_desc("Form Intake", settle=2.6)
    wait_for_tag("reader_root", timeout=20)
    time.sleep(0.9)
    _studio_open_from_reader()
    tap_tag("studio_tab_forms", settle=1.6)
    wait_for_tag("studio_form_input_0", timeout=20)
    time.sleep(0.8)
    screenshot("studio_forms_fa.png")
    tap_tag("studio_form_input_0", settle=0.6)
    type_text("Amin")
    time.sleep(0.4)
    tap_tag("studio_form_input_1", settle=0.6)
    type_text("amin.pulp.local")
    time.sleep(0.4)
    tap_tag("studio_form_check_2", settle=0.6)
    shell("input keyevent 4")
    time.sleep(0.7)
    tap_tag("studio_form_save", settle=0.4)
    _wait_studio_done(45)
    wait_for_tag("studio_form_result", timeout=20)
    screenshot("studio_form_done_fa.png")
    tap_tag("studio_back", settle=1.4)
    tap_top("reader_back", settle=1.4)
    if has_tag("search_clear"):
        tap_tag("search_clear", settle=0.8)
    _reset_continue_to_pdf()
    log = dump_logcat("logcat_studio.txt")
    assert_no_crash(log)
    timing = timing_lines("PulpStudio", "studio_timing.txt")
    for key in ("studio_open", "pages_save", "metadata_save", "encrypt_save", "flatten_save", "compress_save", "redact_export", "form_save"):
        if key not in timing:
            raise EvidenceError(f"studio timing missing {key}: {timing.strip()[-400:]}")
    if "removed=true" not in timing:
        raise EvidenceError("redaction verification did not confirm removal")
    if "verified=true" not in timing:
        raise EvidenceError("metadata verification missing")
    if "verified_locked=true" not in timing:
        raise EvidenceError("encryption verification missing")
    if "verified=3" not in timing:
        raise EvidenceError("form verification did not confirm three fields")


def stage11_backup_phase() -> None:
    print("=== stage 11 backup & restore phase (fa) ===")
    wait_for_tag("library_root", timeout=20)
    tap_tag("backup_button", settle=2.0)
    wait_for_tag("backup_root", timeout=20)
    time.sleep(0.9)
    screenshot("backup_home_fa.png")
    tap_tag("backup_create", settle=0.4)
    wait_for_tag("backup_preview", timeout=45)
    wait_for_tag("backup_validity", timeout=10)
    time.sleep(0.6)
    screenshot("backup_created_fa.png")
    tap_tag("backup_restore", settle=0.4)
    wait_for_tag("backup_restore_result", timeout=60)
    time.sleep(0.6)
    screenshot("backup_restored_fa.png")
    # encrypted backup with passphrase
    tap_tag("backup_passphrase", settle=0.6)
    type_text("pulpbackup1")
    time.sleep(0.5)
    shell("input keyevent 4")
    time.sleep(0.7)
    tap_tag("backup_create", settle=0.4)
    wait_for_tag("backup_encrypted_badge", timeout=45)
    time.sleep(0.6)
    screenshot("backup_encrypted_fa.png")
    # selecting the encrypted file asks for the passphrase
    tap_tag("backup_file_0", settle=1.6)
    wait_for_tag("backup_unlock_passphrase", timeout=15)
    time.sleep(0.4)
    tap_tag("backup_unlock_passphrase", settle=0.6)
    type_text("pulpbackup1")
    time.sleep(0.5)
    shell("input keyevent 4")
    time.sleep(0.7)
    tap_tag("backup_unlock", settle=0.4)
    wait_for_tag("backup_encrypted_badge", timeout=30)
    time.sleep(0.5)
    screenshot("backup_unlock_fa.png")
    tap_tag("backup_back", settle=1.4)
    wait_for_tag("library_root", timeout=15)
    log = dump_logcat("logcat_backup.txt")
    assert_no_crash(log)
    timing = timing_lines("PulpBackup", "backup_timing.txt")
    for key in ("backup_created", "restore_done", "backup_inspect"):
        if key not in timing:
            raise EvidenceError(f"backup timing missing {key}: {timing.strip()[-400:]}")
    if "valid=true" not in timing:
        raise EvidenceError("backup verification did not confirm a valid package")
    if "roundtrip_ok=true" not in timing:
        raise EvidenceError("restore round-trip verification failed")
    if "encrypted=true" not in timing:
        raise EvidenceError("encrypted backup evidence missing")
    if "settings=true" not in timing:
        raise EvidenceError("settings restore missing")


def english_phase() -> None:
    print("=== english screenshots ===")
    tap_tag("language_toggle", settle=1.4)
    wait_for_tag("continue_card", timeout=10)
    screenshot("library_en.png")
    tap_tag("continue_card")
    time.sleep(2.8)
    wait_for_tag("reader_root", timeout=15)
    ensure_chrome()
    screenshot("reader_en.png")
    tap_top("palette_button", settle=1.1)
    screenshot("reader_palette_en.png")
    tap_tag("palette_button", settle=0.8)
    tap_top("pen_button", settle=1.1)
    screenshot("reader_pen_en.png")
    tap_tag("pen_done", settle=0.7)
    tap_top("reader_back", settle=1.4)
    _search_library("Reflow Book")
    tap_desc("Reflow Book", settle=2.0)
    wait_for_tag("reflow_root", timeout=15)
    time.sleep(0.8)
    screenshot("reflow_en.png")
    tap_tag("reflow_back", settle=1.4)
    if has_tag("search_clear"):
        tap_tag("search_clear", settle=0.8)
    # The metrics phase opens the continue card and expects the paged reader, so leave a PDF there.
    _reset_continue_to_pdf()
    dump_logcat("logcat_english.txt")


REL_PKG = "dev.pumpkinlabs.pulp"
REL_ACTIVITY = f"{REL_PKG}/dev.pumpkinlabs.pulp.MainActivity"
REL_PERF_TAG = "book_perf-book-100"


def find_build_tool(name: str) -> str | None:
    direct = shutil.which(name)
    if direct:
        return direct
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or ""
    candidates: list[Path] = []
    if sdk:
        candidates += sorted((Path(sdk) / "build-tools").glob(f"*/{name}"), reverse=True)
    java_home = os.environ.get("JAVA_HOME") or ""
    if java_home:
        candidates.append(Path(java_home) / "bin" / name)
    for candidate in candidates:
        if candidate.exists():
            return str(candidate)
    return None


def sign_release_apk(unsigned: Path) -> Path:
    apksigner = find_build_tool("apksigner")
    keytool = find_build_tool("keytool")
    if not apksigner or not keytool:
        raise EvidenceError("apksigner/keytool not available for signing the release APK")
    work = ROOT / "build" / "release-signing"
    work.mkdir(parents=True, exist_ok=True)
    keystore = work / "evidence.keystore"
    if not keystore.exists():
        subprocess.run(
            [
                keytool, "-genkeypair", "-keystore", str(keystore), "-storepass", "android",
                "-keypass", "android", "-alias", "pulp", "-keyalg", "RSA", "-keysize", "2048",
                "-validity", "10000", "-dname", "CN=Pulp Evidence",
            ],
            check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
        )
    signed = work / "app-x86_64-release-signed.apk"
    subprocess.run(
        [
            apksigner, "sign", "--ks", str(keystore), "--ks-pass", "pass:android",
            "--key-pass", "pass:android", "--out", str(signed), str(unsigned),
        ],
        check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
    )
    return signed


def push_release_fixture() -> None:
    fixture = ROOT / "build" / "legacy-fixture-release"
    subprocess.run(
        [
            sys.executable, str(ROOT / "tools" / "evidence" / "seed_legacy.py"), str(fixture),
            "--package", REL_PKG, "--with-perf",
        ],
        check=True, stdout=subprocess.DEVNULL,
    )
    shell(f"am force-stop {REL_PKG}", check=False)
    tmp = "/data/local/tmp/pulp-release-fixture"
    shell(f"rm -rf {tmp} && mkdir -p {tmp}")
    adb("push", str(fixture / "pulp.db"), f"{tmp}/pulp.db", timeout=120)
    for path in sorted((fixture / "files").rglob("*")):
        if path.is_file():
            rel = str(path.relative_to(fixture / "files"))
            parent = str(Path(rel).parent)
            shell(f"mkdir -p {tmp}/files/{parent}")
            adb("push", str(path), f"{tmp}/files/{rel}", timeout=120)
    uid = shell(f"stat -c %u /data/data/{REL_PKG}").strip()
    shell(
        f"mkdir -p /data/data/{REL_PKG}/databases /data/data/{REL_PKG}/files && "
        f"cp -r {tmp}/files/. /data/data/{REL_PKG}/files/ && "
        f"cp {tmp}/pulp.db /data/data/{REL_PKG}/databases/pulp.db && "
        f"chown -R {uid}:{uid} /data/data/{REL_PKG} && restorecon -R /data/data/{REL_PKG} && rm -rf {tmp}"
    )
    print(f"release fixture pushed (uid {uid})")


def release_phase(release_apk: Path | None) -> dict:
    """Measures the R8 release build on the emulator: cold start, 100-page open, reader RAM."""
    result: dict = {}
    unsigned = pick_artifact("*x86_64*release*.apk")
    if unsigned is None:
        print("WARNING: no x86_64 release APK in ci-artifacts; skipping release measurement")
        return {"release_error": "x86_64 release APK missing"}
    if release_apk is not None:
        result["release_arm64_apk_bytes"] = release_apk.stat().st_size if release_apk.exists() else None
    try:
        print("=== release phase (R8 build, signed with an evidence key) ===")
        signed = sign_release_apk(unsigned)
        adb("root", check=False, timeout=60)
        adb("wait-for-device", timeout=120)
        time.sleep(2)
        out = adb("install", "-r", str(signed), timeout=240)
        if "Success" not in out:
            raise EvidenceError(f"release install failed: {out.strip()[-200:]}")
        push_release_fixture()
        shell(f"am force-stop {REL_PKG}", check=False)
        # First launch after install warms dex/ART and creates the Room WAL; measure the next cold start.
        shell(f"am start -W -n {REL_ACTIVITY}", timeout=90)
        time.sleep(3.0)
        wait_for_tag("library_root", timeout=30)
        # AOT-compile the release package (what a device's background dexopt does after install)
        # so the measurement reflects a baseline-profile-ready install rather than interpreter mode.
        compile_out = shell(f"cmd package compile -m speed -f {REL_PKG}", timeout=240, check=False)
        print(f"release AOT compile: {compile_out.strip()[:120]}")
        time.sleep(1.0)
        # Three cold starts; the emulator is noisy so the median is reported with every sample.
        samples_total: list[int] = []
        samples_wait: list[int] = []
        samples_library: list[int] = []
        samples_frame: list[int] = []
        for attempt in range(3):
            shell(f"am force-stop {REL_PKG}", check=False)
            time.sleep(1.0)
            adb("logcat", "-c", check=False)
            started = shell(f"am start -W -n {REL_ACTIVITY}", timeout=90)
            total = re.search(r"TotalTime:\s*(\d+)", started)
            wait_time = re.search(r"WaitTime:\s*(\d+)", started)
            if total:
                samples_total.append(int(total.group(1)))
            if wait_time:
                samples_wait.append(int(wait_time.group(1)))
            time.sleep(3.0)
            start_log = adb("logcat", "-d", "-s", "PulpStart", timeout=60, check=False)
            (OUT / f"release_pulpstart_log_{attempt + 1}.txt").write_text(start_log)
            lib_ms = re.search(r"cold_start_to_library_ms=(\d+)", start_log)
            frame_ms = re.search(r"first_frame_ms=(\d+)", start_log)
            if lib_ms:
                samples_library.append(int(lib_ms.group(1)))
            if frame_ms:
                samples_frame.append(int(frame_ms.group(1)))
            if attempt < 2:
                time.sleep(2.5)
                wait_for_tag("library_root", timeout=30)
        def _median(values: list[int]):
            ordered = sorted(values)
            return ordered[len(ordered) // 2] if ordered else None
        result["release_cold_start_total_ms"] = _median(samples_total)
        result["release_cold_start_wait_ms"] = _median(samples_wait)
        result["release_cold_start_to_library_ms"] = _median(samples_library)
        result["release_first_frame_ms"] = _median(samples_frame)
        result["release_cold_start_samples"] = {
            "total_ms": samples_total,
            "wait_ms": samples_wait,
            "to_library_ms": samples_library,
            "first_frame_ms": samples_frame,
        }
        time.sleep(3.0)
        wait_for_tag("library_root", timeout=30)
        screenshot("release_library.png")
        node = wait_for_tag(REL_PERF_TAG, timeout=20)
        x, y = bounds_center(node)
        shell(f"input tap {x} {y}")
        time.sleep(3.5)
        wait_for_tag("reader_root", timeout=30)
        timing = adb("logcat", "-d", "-s", "PulpOpen", timeout=60, check=False)
        (OUT / "release_pulpopen_log.txt").write_text(timing)
        opens = [int(v) for v in re.findall(r"open_to_first_page_ms=(\d+)", timing)]
        result["release_open_100p_first_page_ms"] = opens[-1] if opens else None
        tap_to_page = [int(v) for v in re.findall(r"open_tap_to_first_page_ms=(\d+)", timing)]
        result["release_open_100p_tap_to_page_ms"] = tap_to_page[-1] if tap_to_page else None
        time.sleep(1.5)
        meminfo = shell(f"dumpsys meminfo {REL_PKG}", timeout=60, check=False)
        m = re.search(r"TOTAL PSS:\s*(\d+)", meminfo) or re.search(r"TOTAL\s+(\d+)\s+", meminfo)
        result["release_reader_total_pss_mb"] = round(int(m.group(1)) / 1024.0, 1) if m else None
        screenshot("release_reader_100p.png")
        log = dump_logcat("logcat_release.txt")
        assert_no_crash(log)
        ensure_chrome()
        tap_tag("reader_back", settle=1.2)
        print(json.dumps(result, indent=2))
    except Exception as exc:
        result["release_error"] = f"{type(exc).__name__}: {exc}"
        print(f"WARNING: release measurement failed: {result['release_error']}")
    return result


def collect_metrics(release_apk: Path | None) -> dict:
    print("=== metrics ===")
    force_stop()
    time.sleep(1.0)
    adb("logcat", "-c", check=False)
    out = launch(["--es", "pulp.debug.lang", "fa", *EVIDENCE_EXTRAS], wait=True)
    total = re.search(r"TotalTime:\s*(\d+)", out)
    wait_time = re.search(r"WaitTime:\s*(\d+)", out)
    time.sleep(3.5)
    start_log = adb("logcat", "-d", "-s", "PulpStart", timeout=60, check=False)
    lib_ms = re.search(r"cold_start_to_library_ms=(\d+)", start_log)
    frame_ms = re.search(r"first_frame_ms=(\d+)", start_log)
    tap_tag("continue_card")
    time.sleep(3.8)
    wait_for_tag("reader_root", timeout=15)
    log = adb("logcat", "-d", "-s", "PulpOpen", timeout=60, check=False)
    open_ms = [int(v) for v in re.findall(r"open_to_first_page_ms=(\d+)", log)]
    meminfo = shell(f"dumpsys meminfo {PKG}", timeout=60, check=False)
    pss_kb = None
    m = re.search(r"TOTAL PSS:\s*(\d+)", meminfo)
    if not m:
        m = re.search(r"TOTAL\s+(\d+)\s+", meminfo)
    if m:
        pss_kb = int(m.group(1))
    metrics = {
        "package": PKG,
        "cold_start_total_ms": int(total.group(1)) if total else None,
        "cold_start_wait_ms": int(wait_time.group(1)) if wait_time else None,
        "cold_start_to_library_ms": int(lib_ms.group(1)) if lib_ms else None,
        "first_frame_ms": int(frame_ms.group(1)) if frame_ms else None,
        "open_to_first_page_ms": open_ms[-1] if open_ms else None,
        "reader_total_pss_mb": round(pss_kb / 1024.0, 1) if pss_kb else None,
        "debug_x86_64_apk_bytes": APK_PATH.stat().st_size if APK_PATH.exists() else None,
        "release_arm64_apk_bytes": release_apk.stat().st_size if release_apk and release_apk.exists() else None,
        "measured_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
    }
    (OUT / "metrics.json").write_text(json.dumps(metrics, indent=2))
    print(json.dumps(metrics, indent=2))
    return metrics


def collect_a11y() -> None:
    print("=== accessibility dump ===")
    if has_tag("reader_root"):
        tap_top("reader_back", settle=1.4)
    wait_for_tag("library_root", timeout=10)
    root = dump_ui()
    clickable = [n for n in root.iter("node") if n.attrib.get("clickable") == "true"]

    def description_of(node: ET.Element) -> str:
        own = node.attrib.get("content-desc", "").strip()
        if own:
            return own
        for child in node.iter("node"):
            if child is node:
                continue
            desc = child.attrib.get("content-desc", "").strip()
            if desc:
                return desc
        return ""

    described = [(n, description_of(n)) for n in clickable]
    with_desc = [n for n, desc in described if desc]
    missing = [
        {"resource_id": n.attrib.get("resource-id", ""), "class": n.attrib.get("class", "")}
        for n, desc in described
        if not desc
    ]
    report = {
        "screen": "library",
        "clickable_nodes": len(clickable),
        "clickable_with_description": len(with_desc),
        "missing_descriptions": missing,
        "descriptions": [
            {"resource_id": n.attrib.get("resource-id", ""), "description": desc}
            for n, desc in described
            if desc
        ],
    }
    (OUT / "a11y.json").write_text(json.dumps(report, indent=2))
    xml = adb("exec-out", "cat", "/sdcard/pulp_ui.xml", timeout=60, check=False)
    if xml.strip().startswith("<?xml"):
        (OUT / "a11y_library.xml").write_text(xml)
    print(json.dumps(report, indent=2))


def verify_outputs() -> None:
    media = [
        "library_fa.png", "library_en.png", "library_list_fa.png", "library_search_fa.png",
        "reader_fa.png", "reader_en.png", "reader_palette_fa.png", "reader_palette_en.png",
        "reader_pen_fa.png", "reader_pen_en.png", "migration_library_fa.png", "migration_reader_fa.png",
        "reader_zoom_fa.png", "reader_fit_width_fa.png", "reader_continuous_fa.png",
        "reader_pen_styles_fa.png", "reader_highlighter_fa.png", "reader_shapes_fa.png",
        "reader_note_fa.png", "reader_eraser_fa.png", "reader_selection_fa.png",
        "reader_outline_fa.png", "reader_thumbnails_fa.png", "reader_bookmarks_fa.png",
        "reader_page_jump_fa.png", "reader_menu_fa.png", "reader_dim_fa.png",
        "reader_rotated_fa.png", "reader_selection_moved_fa.png",
        "library_reflow_fa.png", "reflow_epub_fa.png", "reflow_epub_image_fa.png",
        "reflow_toc_fa.png", "reflow_chapter_persian_fa.png", "reflow_type_panel_fa.png",
        "reflow_night_font_fa.png", "reflow_night_reading_fa.png", "reflow_bookmarked_fa.png",
        "reflow_fb2_fa.png", "reflow_markdown_fa.png", "reflow_rtf_fa.png", "reflow_plain_fa.png",
        "reflow_en.png",
        "library_office_fa.png", "office_docx_fa.png", "office_docx_table_fa.png",
        "office_odt_fa.png", "office_xlsx_fa.png", "office_xlsx_scrolled_fa.png",
        "office_xlsx_sheet2_fa.png", "office_ods_fa.png", "office_csv_fa.png",
        "office_tsv_fa.png", "office_pptx_fa.png", "office_pptx_slide2_fa.png",
        "office_odp_fa.png",
        "library_media_fa.png", "image_viewer_fa.png", "image_zoomed_fa.png",
        "image_animated_fa.png", "image_bmp_fa.png", "library_comic_fa.png",
        "comic_fa.png", "comic_page2_fa.png", "comic_rtl_fa.png", "comic_cbr_fa.png",
        "archive_zip_fa.png", "archive_folder_fa.png", "archive_inner_pdf_fa.png",
        "archive_inner_md_fa.png", "archive_tar_fa.png",
        "library_media_audio_fa.png", "media_audio_fa.png", "media_playing_fa.png",
        "media_bookmark_fa.png", "subtitle_vtt_fa.png", "subtitle_srt_fa.png",
        "library_code_fa.png", "code_kotlin_fa.png", "code_json_fa.png",
        "code_json_tree_fa.png",
        "library_text_search_fa.png", "text_hit_open_fa.png",
        "reader_search_fa.png", "reader_search_hit_fa.png", "reader_selection_fa.png",
        "study_cards_fa.png", "study_review_front_fa.png", "study_review_back_fa.png",
        "study_notes_fa.png", "study_stats_fa.png", "study_export_fa.png",
        "slice1_tour.gif", "stage3_tools.gif", "stage4_reflow.gif",
    ]
    documents = ["metrics.json", "a11y.json"]
    missing = []
    for name in media:
        path = OUT / name
        if not path.exists() or path.stat().st_size < 2000:
            missing.append(name)
    for name in documents:
        path = OUT / name
        if not path.exists() or path.stat().st_size < 2:
            missing.append(name)
    if missing:
        raise EvidenceError(f"missing evidence outputs: {missing}")
    print(f"all {len(media) + len(documents)} evidence outputs present in {OUT}")


def pick_artifact(pattern: str) -> Path | None:
    for folder in (ROOT / "ci-artifacts", ROOT):
        matches = sorted(folder.glob(pattern))
        if matches:
            return matches[0].resolve()
    return None


def main() -> int:
    global APK_PATH
    if len(sys.argv) >= 2 and sys.argv[1]:
        APK_PATH = Path(sys.argv[1]).resolve()
    else:
        found = pick_artifact("*x86_64*debug*.apk")
        if found is None:
            raise EvidenceError("debug x86_64 APK not found (pass it as argv[1] or place it in ci-artifacts/)")
        APK_PATH = found
    if not APK_PATH.is_file() or APK_PATH.suffix != ".apk":
        raise EvidenceError(f"debug APK is not a readable .apk file: {APK_PATH}")
    if len(sys.argv) >= 3 and sys.argv[2]:
        release_apk = Path(sys.argv[2]).resolve()
    else:
        release_apk = pick_artifact("*arm64-v8a*release*.apk")
    print(f"debug APK: {APK_PATH}")
    print(f"release APK: {release_apk}")
    OUT.mkdir(parents=True, exist_ok=True)
    wait_boot()
    print("emulator booted; screen:", shell("wm size"))
    migration_phase()
    fresh_tour()
    stage3_tools_phase()
    stage4_reflow_phase()
    stage5_office_phase()
    stage6_media_phase()
    stage7_media_phase()
    stage8_search_phase()
    stage9_study_phase()
    stage10_studio_phase()
    stage11_backup_phase()
    english_phase()
    # reader_fa.png: the pen-mode reader shot in Persian is the hero reader screenshot
    shutil.copyfile(OUT / "reader_pen_fa.png", OUT / "reader_fa.png")
    release = release_phase(release_apk)
    metrics = collect_metrics(release_apk)
    merged = dict(metrics)
    for key, value in release.items():
        if key != "release_arm64_apk_bytes":
            merged[key] = value
    if release.get("release_arm64_apk_bytes") is not None:
        merged["release_arm64_apk_bytes"] = release["release_arm64_apk_bytes"]
    (OUT / "metrics.json").write_text(json.dumps(merged, indent=2))
    collect_a11y()
    verify_outputs()
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception as exc:
        print(f"EVIDENCE FAILED: {exc}", file=sys.stderr)
        try:
            dump_logcat("logcat_failure.txt", lines=4000)
        except Exception:
            pass
        try:
            data = adb("exec-out", "screencap", "-p", timeout=60, binary=True)
            if data.startswith(b"\x89PNG"):
                (OUT / "failure.png").write_bytes(data)
        except Exception:
            pass
        sys.exit(1)
