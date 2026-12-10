#!/usr/bin/env python3
"""
v14.3.6 — visual QA on a REAL-GPU emulator image (google_apis; ATD renders black screenshots).
  part "app": every tab / sheet scrolled top→bottom, in the user's skin (Nothing) + the classic skin, + large font.
  part "overlay": floating Purrsi + Dynamic Island on the home screen: idle, tap / long-press / drag, charger,
                  low battery, notification, timer, star game, landscape.
Output: <out>/shots/V_*.png + <out>/ui/V_*.xml + <out>/visual.txt (one line per shot, with overflow hints).
Usage: visual_qa.py <out> <pkg> <act> app|overlay
"""
import hashlib, re, subprocess, sys, time, xml.etree.ElementTree as ET

out, pkg, act, part = sys.argv[1:5]
subprocess.run("adb root >/dev/null 2>&1; sleep 3; adb wait-for-device", shell=True, timeout=60)  # google_apis allows root → prefs editable
LOG = open(f"{out}/visual.txt", "a")
PREFS = f"/data/data/{pkg}/shared_prefs/purrsi_companion_prefs.xml"


def sh(c, t=60):
    try:
        return subprocess.run(c, shell=True, capture_output=True, text=True, timeout=t).stdout
    except Exception:
        return ""


def tl(m):
    line = time.strftime("[%H:%M:%S] ") + m
    print(line)
    LOG.write(line + "\n"); LOG.flush()
    open(f"{out}/timeline.txt", "a").write(line + "\n")


def alive(): return sh(f"adb shell pidof {pkg}").strip() != ""


def dump(tag):
    sh(f"adb shell uiautomator dump /sdcard/v.xml >/dev/null 2>&1; adb pull /sdcard/v.xml {out}/ui/V_{tag}.xml >/dev/null 2>&1")
    try:
        return ET.parse(f"{out}/ui/V_{tag}.xml").getroot()
    except Exception:
        return None


def nodes(root):
    if root is None: return []
    res = []
    for n in root.iter("node"):
        m = re.findall(r"\d+", n.get("bounds", ""))
        if len(m) != 4: continue
        x1, y1, x2, y2 = map(int, m)
        res.append(dict(t=(n.get("text") or ""), d=(n.get("content-desc") or ""), c=n.get("class", ""), pkg=n.get("package", ""),
                        x=(x1 + x2) // 2, y=(y1 + y2) // 2, b=(x1, y1, x2, y2), clk=n.get("clickable") == "true"))
    return res


def find(root, *labels):
    ns = nodes(root)
    for n in ns:
        for l in labels:
            if l and (l == n["t"].strip() or l == n["d"].strip()): return n
    for n in ns:
        for l in labels:
            if l and len(l) > 2 and (l in n["t"] or l in n["d"]): return n
    return None


def tap_xy(x, y, wait=1.6): sh(f"adb shell input tap {x} {y}"); time.sleep(wait)
def tap(n, wait=1.6): tap_xy(n["x"], n["y"], wait)
def back(wait=1.2): sh("adb shell input keyevent KEYCODE_BACK"); time.sleep(wait)
def home(wait=1.5): sh("adb shell input keyevent KEYCODE_HOME"); time.sleep(wait)


SCREEN_W, SCREEN_H = 1080, 2400


def clear_sys_dialogs(tag="d"):
    """Fresh-boot «System UI / Pixel Launcher isn't responding» dialogs are modal and eat taps → press «Wait»."""
    for _ in range(3):
        r = dump(f"dlg_{tag}")
        ns = nodes(r)
        if not any("isn't responding" in n["t"] or "پاسخ نمی" in n["t"] for n in ns):
            return
        w = next((n for n in ns if n["t"].strip() in ("Wait", "منتظر بمانید", "صبر کنید")), None)
        if w: tap(w, 1.0)
        else: back(1.0)
        tl(f"dismissed a system ANR dialog ({tag})")
_last = {"h": None}


def shot(tag, note=""):
    clear_sys_dialogs(tag)
    p = f"{out}/shots/V_{tag}.png"
    sh(f"adb exec-out screencap -p > {p}")
    try:
        h = hashlib.md5(open(p, "rb").read()).hexdigest()
    except Exception:
        h = None
    r = dump(tag)
    hints = overflow_hints(r)
    tl(f"SHOT {tag} {note} {('| hints: ' + '; '.join(hints[:6])) if hints else ''}")
    return h


def overflow_hints(root):
    """Text nodes that stick out of the screen or are cut by an ellipsis — cheap automatic hints."""
    hs = []
    for n in nodes(root):
        if n["pkg"] != pkg: continue
        x1, y1, x2, y2 = n["b"]
        t = n["t"].strip()
        if not t: continue
        if x1 < 0 or x2 > SCREEN_W + 2: hs.append(f"offscreen-x «{t[:30]}» {n['b']}")
        if t.endswith("…") and len(t) < 12: hs.append(f"short-ellipsis «{t}»")
    return hs


def scroll_shots(tag, max_pages=14, x=540, y1=1900, y2=700):
    prev = None
    for i in range(max_pages):
        h = shot(f"{tag}_{i:02d}")
        if h and h == prev: break
        prev = h
        sh(f"adb shell input swipe {x} {y1} {x} {y2} 450"); time.sleep(1.3)


def launch(extra="", wait=6):
    # the whole command is quoted for the device shell, so «--es prefill_prompt 'تایمر ۲ دقیقه'» stays ONE argument
    sh(f"""adb shell "am start -W -n {pkg}/{act} {extra}" """); time.sleep(wait)


def burst(tag, n=4, gap=0.45):
    """Several quick captures — tells a transition frame from a stuck state (screencap alone can show stale layers)."""
    t0 = time.time()
    for k in range(n):
        sh(f"adb exec-out screencap -p > {out}/shots/V_{tag}_b{k}.png"); time.sleep(gap)
    tl(f"BURST {tag} x{n} in {time.time() - t0:.1f}s")


def set_pref_string(key, value):
    sh(f"adb shell am force-stop {pkg}"); time.sleep(1)
    cur = sh(f"adb shell cat {PREFS}")
    if f'name="{key}"' in cur:
        sh(f"""adb shell "sed -i 's|<string name=\\"{key}\\">[^<]*</string>|<string name=\\"{key}\\">{value}</string>|' {PREFS}" """)
    else:
        sh(f"""adb shell "sed -i 's|</map>|<string name=\\"{key}\\">{value}</string></map>|' {PREFS}" """)
    tl(f"pref {key}={value}: {'ok' if value in sh(f'adb shell cat {PREFS}') else 'NOT SET'}")


def tab(*labels):
    r = dump("tab")
    n = find(r, *labels)
    if n: tap(n, 2.0)
    return n is not None


def skip_onboarding(max_steps=12):
    """A fresh install opens the welcome pages over the tabs, so every shot showed the welcome page.
    Skip them (or page through) until the tab bar is reachable."""
    for _ in range(max_steps):
        r = dump("onb")
        nxt = find(r, "بعدی", "Next")
        skip = find(r, "رد کردن", "Skip")
        if nxt is None and skip is None:
            tl("onboarding: done")
            return True
        if skip is not None:
            tap(skip, 2.5); tl("onboarding: skipped")
        else:
            tap(nxt, 2.5); tl("onboarding: next")
    return False


def app_tour(skin):
    tl(f"=== app tour, skin={skin}")
    launch(wait=8)
    skip_onboarding()
    tab("صدا", "Voice"); shot(f"{skin}_voice")
    tab("گفتگو", "Chat"); shot(f"{skin}_chat_empty")
    # a real local answer + a long message, to see bubbles
    launch(f"--ei open_tab 1 --es prefill_prompt 'وضعیت باتری'", wait=7); shot(f"{skin}_chat_battery")
    launch(f"--ei open_tab 1 --es prefill_prompt 'ساعت چنده'", wait=7); shot(f"{skin}_chat_time")
    tab("میز کار", "Hub")
    for sub in ["امروز", "تمرکز و کارها", "روتین‌ها"]:
        r = dump("sub"); n = find(r, sub)
        if n:
            tap(n, 2.0); scroll_shots(f"{skin}_hub_{sub.replace(' ', '_')}", max_pages=10)
            for _ in range(10): sh("adb shell input swipe 540 700 540 1900 200")
    tab("صدا", "Voice")
    r = dump("set"); n = find(r, "تنظیمات", "Settings")
    if n:
        tap(n, 2.0); scroll_shots(f"{skin}_settings", max_pages=16); back()
    r = dump("studio"); n = find(r, "ظاهر", "Style", "Look")
    if n:
        tap(n, 2.0); scroll_shots(f"{skin}_studio", max_pages=6)
        r = dump("themes"); t = find(r, "تم‌ها", "Themes")
        if t: tap(t, 2.0); scroll_shots(f"{skin}_themes", max_pages=8); back()
        back()
    for lbl, tg in [("تمرکز", "focus"), ("کلیپبورد", "clip"), ("کپسول بالا", "capsule")]:
        r = dump(tg); n = find(r, lbl)
        if n:
            tap(n, 2.0); shot(f"{skin}_tile_{tg}"); back()
    if not alive(): tl("!!! app died during the tour")


def part_app():
    clear_sys_dialogs("start")
    launch(wait=10)
    app_tour("classic")
    set_pref_string("dex_v137_app_skin", "nothing")
    app_tour("nothing")
    tl("=== large font (1.3)")
    sh("adb shell settings put system font_scale 1.3"); time.sleep(2)
    launch(wait=8)
    skip_onboarding()
    tab("صدا", "Voice"); shot("nothing_font13_voice")
    tab("گفتگو", "Chat"); shot("nothing_font13_chat")
    tab("میز کار", "Hub"); scroll_shots("nothing_font13_hub", max_pages=5)
    tab("صدا", "Voice")
    r = dump("set"); n = find(r, "تنظیمات", "Settings")
    if n: tap(n, 2.0); scroll_shots("nothing_font13_settings", max_pages=6); back()
    sh("adb shell settings put system font_scale 1.0")


def overlay_windows():
    """Frames of the app's overlay windows (island strip + floating pet)."""
    w = sh("adb shell dumpsys window windows")
    res = []
    for blk in w.split("Window #"):
        if pkg not in blk or "TYPE_APPLICATION_OVERLAY" not in blk and "ty=APPLICATION_OVERLAY" not in blk: continue
        m = re.search(r"mFrame=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", blk) or re.search(r"frame=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", blk)
        if m: res.append(tuple(map(int, m.groups())))
    return res


def part_overlay():
    sh(f"adb shell cmd notification allow_listener {pkg}/com.purrsi.DexNotificationListenerService")
    clear_sys_dialogs("start")
    set_pref_string("dex_v137_app_skin", "nothing")
    launch(wait=8)
    skip_onboarding()
    r = dump("show"); n = find(r, "نمایش روی صفحه", "Show on screen", "Show on Screen")
    if n is None and find(r, "فعال روی صفحه", "Active on Screen"): tl("overlay already running")
    if n: tap(n, 4.0)
    else: tl("show-on-screen button not found")
    home(4)
    wins = overlay_windows(); tl(f"overlay windows: {wins}")
    shot("ov_home_idle")
    time.sleep(6); shot("ov_home_idle_6s")
    island = None; pet = None
    for f in wins:
        x1, y1, x2, y2 = f
        if x2 - x1 >= SCREEN_W - 4 and (y2 - y1) < 600: island = f
        elif (x2 - x1) < SCREEN_W - 4: pet = f
    tl(f"island={island} pet={pet}")
    # island: tap → expand, tap again → collapse, long-press
    ix, iy = (SCREEN_W // 2, (island[1] + min(island[3], island[1] + 120)) // 2) if island else (SCREEN_W // 2, 110)
    # the expanded island auto-collapses after 9 s (scheduleIslandAutoCollapse) and a burst takes ~10 s on the
    # emulator — so the "tap again" check must come right after one quick shot, or it re-expands a closed island
    clear_sys_dialogs("pre_island"); sh(f"adb shell input tap {ix} {iy}"); time.sleep(1.0); shot("ov_island_tap_1s")
    tap_xy(ix, iy, 1.5); shot("ov_island_tap_again")
    sh(f"adb shell input tap {ix} {iy}"); time.sleep(11); shot("ov_island_autocollapse_11s")
    sh(f"adb shell input swipe {ix} {iy} {ix} {iy} 900"); time.sleep(1.2); shot("ov_island_longpress")
    back(); home(2)
    # pet: tap, double tap, drag
    if pet:
        px, py = (pet[0] + pet[2]) // 2, (pet[1] + pet[3]) // 2
        tap_xy(px, py, 1.0); shot("ov_pet_tap")
        time.sleep(2.5); shot("ov_pet_tap_3s")
        sh(f"adb shell input tap {px} {py}; adb shell input tap {px} {py}"); time.sleep(1.0); shot("ov_pet_doubletap")
        sh(f"adb shell input swipe {px} {py} 250 1500 900"); time.sleep(1.5); shot("ov_pet_dragged")
        tl(f"overlay after drag: {overlay_windows()}")
        sh(f"adb shell input swipe 250 1500 {SCREEN_W - 120} 900 900"); time.sleep(1.5); shot("ov_pet_dragged_edge")
        home(2)
    # charger / battery
    sh("adb shell dumpsys battery unplug; adb shell dumpsys battery set level 64"); time.sleep(2)
    sh("adb shell dumpsys battery set ac 1"); burst("ov_charging", 4, 0.5); shot("ov_charging_1s")
    time.sleep(2.5); shot("ov_charging_4s")
    sh("adb shell dumpsys battery set ac 0"); burst("ov_unplugged", 3, 0.5); shot("ov_unplugged")
    clear_sys_dialogs("pre_low")
    sh("adb shell dumpsys battery set level 9"); burst("ov_battery_low", 4, 0.6); shot("ov_battery_low")
    sh("adb shell dumpsys battery set level 100"); time.sleep(1)
    sh("adb shell dumpsys battery set ac 1"); burst("ov_battery_full", 4, 0.6)
    sh("adb shell dumpsys battery reset"); time.sleep(2)
    # notification (a messenger-like conversation from the shell)
    sh("""adb shell "cmd notification post -S bigtext -t 'علی رضایی' dexqa1 'سلام! فردا ساعت ۵ میای جلسه؟ یه چیز مهم هم باید بهت بگم'" """)
    burst("ov_notif", 4, 0.5); shot("ov_notif_1s")
    time.sleep(3); shot("ov_notif_4s")
    sh("""adb shell "cmd notification post -S bigtext -t 'Sara' dexqa2 'Are you coming tomorrow? It is a very long message to check how the island cuts long English text.'" """)
    time.sleep(1.5); shot("ov_notif_en")
    # silent / vibrate
    sh("adb shell cmd audio set-ringer-mode SILENT 2>/dev/null || adb shell media volume --stream 2 --set 0"); time.sleep(1.5); shot("ov_silent")
    sh("adb shell cmd audio set-ringer-mode NORMAL 2>/dev/null"); time.sleep(1.5)
    # timer on the island (local command), then home
    launch("--ei open_tab 1 --es prefill_prompt 'تایمر ۲ دقیقه'", wait=6); home(1); burst("ov_timer", 4, 0.5); shot("ov_timer")
    time.sleep(4); shot("ov_timer_4s")
    tap_xy(ix, iy, 1.5); shot("ov_timer_expanded"); back(); home(2)
    launch("--ei open_tab 1 --es prefill_prompt 'تایمر رو لغو کن'", wait=5); home(2)
    # star game
    launch("--ei open_tab 1 --es prefill_prompt 'بیا بازی کنیم'", wait=6); home(1); burst("ov_game", 4, 0.5); shot("ov_game_1")
    time.sleep(3); shot("ov_game_2")
    sh(f"adb shell input swipe {ix} {iy} {ix} {iy} 1200"); time.sleep(2); shot("ov_game_stopped")
    home(2)
    # shake (emulator accelerometer)
    for v in ["25:0:9.8", "-25:0:9.8", "25:0:9.8", "-25:0:9.8", "0:9.8:0"]:
        sh(f"adb emu sensor set acceleration {v}"); time.sleep(0.15)
    time.sleep(0.8); shot("ov_shake")
    time.sleep(3)
    # landscape
    sh("adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1"); time.sleep(3)
    shot("ov_landscape"); tl(f"overlay landscape: {overlay_windows()}")
    sh("adb shell settings put system user_rotation 0"); time.sleep(3); shot("ov_portrait_again")
    # app open with the pet on top + chat with the overlay running
    launch(wait=6); shot("ov_app_open")
    launch("--ei open_tab 1 --es prefill_prompt 'وضعیت باتری'", wait=6); shot("ov_app_chat")
    home(3); time.sleep(50); shot("ov_idle_60s")
    if not alive(): tl("!!! app died during the overlay tour")


if part == "app":
    part_app()
else:
    part_overlay()
tl("visual done")
