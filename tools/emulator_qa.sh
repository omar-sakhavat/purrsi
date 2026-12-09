#!/usr/bin/env bash
# Purrsi — automated on-emulator QA (crash hunt + UI crawl + soak + monkey + jank/CPU stats).
# Usage: bash tools/emulator_qa.sh <path-to-apk>      Output: $QA_OUT (default qa_out/)
set -u
APK="$1"
OUT="${QA_OUT:-qa_out}"
PKG="app.purrsi"
ACT="com.purrsi.MainActivity"
SOAK_SECS="${QA_SOAK_SECS:-240}"
MONKEY_EVENTS="${QA_MONKEY_EVENTS:-2500}"
# v14.3.5 fast mode: QA_SUITE = all | perf | func | crawl | soak | stress(=crawl+soak) | visual | visualo, comma list allowed — CI runs the suites on parallel runners
SUITE="${QA_SUITE:-all}"
want() { [ "$SUITE" = all ] || [[ ",$SUITE," == *",$1,"* ]]; }
mkdir -p "$OUT/shots" "$OUT/ui"
TL="$OUT/timeline.txt"; : > "$TL"
# An empty or missing APK used to fail silently: adb printed a warning, the app was
# never installed, and every later check ran against the launcher.
if [ -z "${APK:-}" ] || [ ! -f "$APK" ]; then
  echo "[FATAL] APK not found: '${APK:-}'" | tee -a "$TL"
  exit 1
fi

log()   { echo "[$(date +%H:%M:%S)] $*" | tee -a "$TL"; }
# A sleeping display gives a black screencap (and no pixels for a visual check).
# Wake the device and keep it awake before every capture.
wake()  { adb shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1; adb shell wm dismiss-keyguard >/dev/null 2>&1; }
shot()  { wake; sleep 0.4; adb exec-out screencap -p > "$OUT/shots/$1.png" 2>/dev/null; }
apppid(){ adb shell pidof "$PKG" 2>/dev/null | tr -d '\r'; }
focus() { adb shell dumpsys window 2>/dev/null | grep -m1 -E "mCurrentFocus" | tr -d '\r'; }
cpu()   { adb shell top -b -n 1 2>/dev/null | grep -E "$PKG" | head -3 | tr -s ' ' | tee -a "$OUT/cpu_samples.txt" >/dev/null; }
launch(){ adb shell am start -W -n "$PKG/$ACT" >/dev/null 2>&1; }

# ---------- setup ----------
API=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
log "Device API=$API model=$(adb shell getprop ro.product.model | tr -d '\r')"
adb root >/dev/null 2>&1; sleep 3; adb wait-for-device
adb shell svc power stayon true
adb shell settings put system screen_off_timeout 2147483647
wake
tl0=$(adb shell dumpsys power 2>/dev/null | grep -m1 -E "Display Power: state=|mWakefulness=" | tr -d '\r')
log "display: ${tl0:-unknown}"
adb shell settings put global window_animation_scale 1
adb shell settings put global transition_animation_scale 1
adb shell settings put global animator_duration_scale 1
adb install -r -g "$APK" 2>&1 | tee -a "$TL"
adb shell appops set "$PKG" SYSTEM_ALERT_WINDOW allow
adb shell pm grant "$PKG" android.permission.RECORD_AUDIO 2>/dev/null
[ "$API" -ge 33 ] && adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS 2>/dev/null
if adb shell pm path com.google.android.gms 2>/dev/null | grep -q package; then
  log "settling 45s (fresh-boot GMS churn causes system-wide ANRs unrelated to the app)"; sleep 45
else
  log "suite=$SUITE · no GMS on this image (ATD) → settling 5s"; sleep 5
fi
adb logcat -b all -c
adb logcat -b all -v threadtime > "$OUT/logcat_full.txt" 2>&1 &
LOGCAT_PID=$!

record() { adb shell screenrecord --time-limit 170 --bit-rate 2000000 "/sdcard/$1.mp4" >/dev/null 2>&1 & }

if want perf; then
# ---------- phase 0: A/B idle performance (baseline APK vs this APK, same emulator) ----------
idle_perf() {  # $1 = tag ; measures 60 s idle on the home stage
  local tag="$1"
  adb shell am force-stop "$PKG"; sleep 2
  adb shell am start -W -n "$PKG/$ACT" >/dev/null 2>&1; sleep 20
  local pid; pid=$(apppid)
  [ -z "$pid" ] && { echo "| $tag | app not running | | | |" >> "$OUT/perf_ab.md"; return; }
  adb shell dumpsys gfxinfo "$PKG" reset >/dev/null 2>&1
  local hz; hz=100
  local t0; t0=$(adb shell cat /proc/$pid/stat | awk '{print $14+$15}')
  sleep 60
  local t1; t1=$(adb shell cat /proc/$pid/stat | awk '{print $14+$15}')
  local cpu=$(( (t1 - t0) * 100 / (60 * hz) ))
  adb shell dumpsys gfxinfo "$PKG" > "$OUT/gfx_idle_$tag.txt" 2>&1
  local frames; frames=$(grep -m1 "Total frames rendered" "$OUT/gfx_idle_$tag.txt" | grep -oE "[0-9]+$")
  local slowui; slowui=$(grep -m1 "Number Slow UI thread" "$OUT/gfx_idle_$tag.txt" | grep -oE "[0-9]+$")
  adb shell top -H -b -n 1 -p "$pid" 2>/dev/null | head -22 > "$OUT/threads_idle_$tag.txt"
  adb exec-out screencap -p > "$OUT/shots/idle_$tag.png" 2>/dev/null
  echo "| $tag | ${cpu}% of one core | ${frames:-?} frames / 60 s | ${slowui:-?} | $(adb shell dumpsys meminfo $PKG | grep -m1 'TOTAL PSS' | grep -oE '[0-9]+' | head -1) KB PSS |" >> "$OUT/perf_ab.md"
  log "idle perf [$tag]: cpu=${cpu}% frames=${frames} slowUI=${slowui}"
  # v14.3.5: second window — the screen has now been untouched for >80 s (idle calm should have frozen the skin fx)
  adb shell dumpsys gfxinfo "$PKG" reset >/dev/null 2>&1
  local c0; c0=$(adb shell cat /proc/$pid/stat | awk '{print $14+$15}')
  sleep 30
  local c1; c1=$(adb shell cat /proc/$pid/stat | awk '{print $14+$15}')
  local ccpu=$(( (c1 - c0) * 100 / (30 * hz) ))
  local cfr; cfr=$(adb shell dumpsys gfxinfo "$PKG" | grep -m1 "Total frames rendered" | grep -oE "[0-9]+$")
  local calmlog; calmlog=$(adb logcat -d -s DexDiag:W 2>/dev/null | grep -c "idle calm on")
  echo "| $tag (untouched >80 s) | ${ccpu}% of one core (30 s) | ${cfr:-?} frames / 30 s | | calm-log=${calmlog} |" >> "$OUT/perf_ab.md"
  log "idle calm [$tag]: cpu=${ccpu}% frames=${cfr}"
}
echo "| build | idle CPU (60 s, home stage) | frames rendered | slow UI-thread frames | memory |" > "$OUT/perf_ab.md"
echo "|---|---|---|---|---|" >> "$OUT/perf_ab.md"
if [ -n "${QA_BASE_APK:-}" ] && [ -f "${QA_BASE_APK}" ]; then
  log "PHASE 0 A/B: baseline $(basename "$QA_BASE_APK")"
  adb uninstall "$PKG" >/dev/null 2>&1
  adb install -r -g "$QA_BASE_APK" 2>&1 | tail -1 | tee -a "$TL"
  adb shell appops set "$PKG" SYSTEM_ALERT_WINDOW allow
  idle_perf baseline
  log "PHASE 0 A/B: candidate (upgrade-install over baseline, data kept)"
  adb install -r -g "$APK" 2>&1 | tail -1 | tee -a "$TL"
  adb shell appops set "$PKG" SYSTEM_ALERT_WINDOW allow
  idle_perf candidate
else
  idle_perf candidate
fi

# ---------- v14.3.4: Baseline Profile state (the phone reported 262144 = verifier unsupported on Android 11) ----------
{
  echo "dexopt before:"; adb shell dumpsys package dexopt | grep -A3 "\[$PKG\]" | head -5
  echo "profileinstaller broadcast:"; adb shell am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE "$PKG/androidx.profileinstaller.ProfileInstallReceiver" 2>&1 | tail -1
  sleep 2; adb shell cmd package compile -m speed-profile -f "$PKG" 2>&1 | tail -1
  echo "dexopt after speed-profile compile:"; adb shell dumpsys package dexopt | grep -A3 "\[$PKG\]" | head -5
} > "$OUT/baseline_profile.txt" 2>&1
log "baseline profile: $(grep -m1 -oE 'status=[a-z-]+' "$OUT/baseline_profile.txt" | tail -1)"

fi # perf

if want func; then
# ---------- phase 1: cold start ----------
log "PHASE 1 cold start"
record rec1_coldstart_crawl
adb shell dumpsys gfxinfo "$PKG" reset >/dev/null 2>&1
adb shell am start -W -n "$PKG/$ACT" 2>&1 | tee "$OUT/cold_start.txt" | tee -a "$TL"
sleep 12; shot 01_main; cpu
[ -z "$(apppid)" ] && log "!!! APP DIED during cold start"
sleep 20; cpu
adb shell dumpsys gfxinfo "$PKG" > "$OUT/gfxinfo_main_idle.txt" 2>&1

# ---------- phase F: scripted functional tests (settings key, connection test, chat, voice) ----------
log "PHASE F functional tests"
python3 - "$OUT" "$PKG" "$ACT" <<'PY'
import subprocess, re, sys, time, xml.etree.ElementTree as ET
out, pkg, act = sys.argv[1:4]
R=[]
def sh(c): return subprocess.run(c, shell=True, capture_output=True, text=True).stdout
def tl(m):
    line=time.strftime("[%H:%M:%S] ")+m; print(line); open(f"{out}/timeline.txt","a").write(line+"\n")
def alive(): return sh(f"adb shell pidof {pkg}").strip()!=""
def dump(tag):
    sh(f"adb shell uiautomator dump /sdcard/f.xml >/dev/null 2>&1; adb pull /sdcard/f.xml {out}/ui/F_{tag}.xml >/dev/null 2>&1")
    try: return ET.parse(f"{out}/ui/F_{tag}.xml").getroot()
    except Exception: return None
def nodes(root):
    if root is None: return []
    res=[]
    for n in root.iter("node"):
        m=re.findall(r"\d+", n.get("bounds",""))
        if len(m)!=4: continue
        x1,y1,x2,y2=map(int,m)
        res.append(dict(t=(n.get("text") or ""), d=(n.get("content-desc") or ""), c=n.get("class",""),
                        pkg=n.get("package",""), x=(x1+x2)//2, y=(y1+y2)//2, clk=n.get("clickable")=="true"))
    return res
def find(root, *labels, cls=None):
    # v14.3.4: exact text / content-desc first — a substring hit used to tap hint text such as
    # «… تصویر ارسال کنید» or «… روی میکروفون بزنید» instead of the Send / mic button.
    ns=[n for n in nodes(root) if not cls or cls in n["c"]]
    if not labels: return ns[0] if ns else None
    for n in ns:
        for l in labels:
            if l and (l == n["t"].strip() or l == n["d"].strip()): return n
    for n in ns:
        for l in labels:
            if l and len(l)>3 and l in n["t"]: return n
    return None
def tap(n): sh(f"adb shell input tap {n['x']} {n['y']}"); time.sleep(1.8)
def wait_find(tag, *labels, cls=None, tries=6):
    for i in range(tries):
        r=dump(f"{tag}{i}")
        n=find(r,*labels,cls=cls)
        if n and n.get("pkg")==pkg: return r,n
        anr_guard(f"{tag}{i}")
        if not any(nd["pkg"]==pkg for nd in nodes(r)):
            sh(f"adb shell am start -n {pkg}/{act}")
        time.sleep(4)
    return r,None
def texts(root): return " | ".join(sorted({n["t"].strip() for n in nodes(root) if n["t"].strip() and n["pkg"]==pkg}))[:1500]
def shot(t): sh(f"adb exec-out screencap -p > {out}/shots/F_{t}.png")
def anr_guard(tag):
    r=dump(tag+"_anr")
    w=find(r,"Wait","صبر کنید")
    if w and any("isn't responding" in n["t"] or "پاسخ نمی" in n["t"] for n in nodes(r)):
        tl("  ANR dialog seen -> Wait"); tap(w); return True
    return False
def result(name, ok, detail=""):
    R.append((name, ok, detail)); tl(f"  [{'PASS' if ok else 'FAIL'}] {name} {detail[:300]}")

sh(f"adb shell am start -W -n {pkg}/{act}"); time.sleep(6); anr_guard("start")

# F1 — open settings, store a well-formed fake key, run the connection test (real network via cloak nodes)
root,s=wait_find("home","تنظیمات","Settings")
if not s: result("F1 open settings", False, "settings button not found: "+texts(root))
else:
    tap(s); time.sleep(1.5); root,ed=wait_find("settings", cls="EditText"); shot("settings")
    if not ed: result("F1 key field", False, texts(root))
    else:
        tap(ed); sh("adb shell input keyevent KEYCODE_MOVE_END")
        for _ in range(60): sh("adb shell input keyevent KEYCODE_DEL")
        sh("adb shell input text AIzaSyQAdummyKEY0000000000000000000000x"); time.sleep(1)
        sh("adb shell input keyevent KEYCODE_BACK"); time.sleep(1)  # hide IME
        root=dump("settings2"); sv=find(root,"ذخیره","Save")
        if sv: tap(sv)
        root=dump("settings3"); bt=find(root,"بررسی وضعیت اتصال","Test Connection")
        if not bt: result("F1 connection test button", False, texts(root))
        else:
            tap(bt); t0=time.time(); msg=""
            while time.time()-t0 < 75:
                time.sleep(5); anr_guard("conn")
                if not alive(): break
                r=dump("conn"); tx=texts(r)
                if "در حال بررسی" not in tx and "Checking" not in tx: msg=tx; break
            shot("conn_result")
            result("F1 connection test (fake key) completes without crash", alive(), msg)
    sh("adb shell input keyevent KEYCODE_BACK"); time.sleep(1.5)

# F2 — chat: send a message with the fake key -> must show a friendly error, never crash
if not alive(): sh(f"adb shell am start -W -n {pkg}/{act}"); time.sleep(5)
root,ct=wait_find("home2","گفتگو","Chat")
if not ct: result("F2 chat tab", False, texts(root))
else:
    tap(ct); time.sleep(1.5); root,ed=wait_find("chat", cls="EditText")
    if not ed: result("F2 chat input", False, texts(root))
    else:
        tap(ed); sh("adb shell input text hello%sPurrsi")
        for _w in range(20):   # v14.3.4: the emulator types slowly; hiding the keyboard early cut the text ("hello D")
            time.sleep(1); _e=find(dump(f"chat_typing{_w}"), cls="EditText")
            if _e and "hello Purrsi" in _e["t"]: break
        sh("adb shell input keyevent KEYCODE_BACK"); time.sleep(1)  # hide IME so Send is visible
        _e=find(dump("chat_typed"), cls="EditText")
        if _e and "hello Purrsi" in _e["t"]:
            r,snd=wait_find("chat_send","ارسال","Send", tries=3)
            if snd: tap(snd)
            else: sh("adb shell input keyevent KEYCODE_ENTER")
            time.sleep(2)
            _e = find(dump("chat_after_send"), cls="EditText")
            sent = _e is not None and "hello" not in _e["t"]   # input cleared => message was submitted
        else:
            # v14.3.5: the light ATD image has no keyboard (IME) → deliver the message with the app's prefill intent
            tl("  no IME typing on this image -> prefill_prompt")
            sh(f"adb shell \"am start -n {pkg}/{act} --ei open_tab 1 --es prefill_prompt 'hello Purrsi'\"")
            time.sleep(3)
            sent = "hello Purrsi" in texts(dump("chat_after_prefill"))
        # v14.3.4: with a fake Gemini key the free Cloudflare fallback may really answer — that is a pass too
        F2_DONE=["معتبر","کلید","سهمیه","ارتباط","Invalid","quota","failed","آفلاین","Cloudflare","کپی","Copy"]
        t0=time.time(); tx=""
        while time.time()-t0 < 70:
            time.sleep(6); anr_guard("chat")
            if not alive(): break
            tx=texts(dump("chat_wait"))
            if any(k in tx for k in F2_DONE): break
        shot("chat_result")
        shown = any(k in tx for k in F2_DONE)
        result("F2 chat send (fake key) -> reply or clear error bubble, no crash", alive() and sent and shown, f"sent={sent} shown={shown} :: {tx}")
    sh("adb shell input keyevent KEYCODE_BACK"); time.sleep(1)

# F3 — voice: tap mic, stay 15 s (emulator has no mic input), stop; must not crash / ANR
if not alive(): sh(f"adb shell am start -W -n {pkg}/{act}"); time.sleep(5)
root,vt=wait_find("home3","صدا","Voice", tries=3)
if vt: tap(vt)
root,mic=wait_find("voice","میکروفون","Microphone")
if not mic: result("F3 mic button", False, texts(root))
else:
    tap(mic); time.sleep(15); anr_guard("voice"); shot("voice_on")
    tx=texts(dump("voice_on")); ok=alive()
    listening = any(k in tx for k in ["گوش","Listening","در حال","پایان صحبت","کلید"])
    st=find(dump("voice_on2"),"توقف صدا","Stop voice")
    if st: tap(st)
    time.sleep(2)
    result("F3 voice start -> listening/clear state, stop, no crash", ok and alive() and listening, f"listening={listening} :: {tx}")

# F4 — rotation/config change while on chat (state restore path)
if not alive(): sh(f"adb shell am start -W -n {pkg}/{act}"); time.sleep(5)
sh("adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1"); time.sleep(4)
sh("adb shell settings put system user_rotation 0"); time.sleep(4); anr_guard("rot")
result("F4 rotate landscape/portrait -> no crash", alive())

# v14.3.4 — F5/F6: Siri-style local-first. Exact phone commands are answered ON THE PHONE (no AI; works with the fake key).
# The prompt is delivered with the app's own "prefill_prompt" intent (same path as the quick-action shortcut), so slow
# emulator typing can't cut it and Persian text works.
def chat_prompt(tag, text, want, tries=20, diag=None):
    if not alive(): sh(f"adb shell am start -W -n {pkg}/{act}"); time.sleep(5)
    t0=time.time()
    since=sh("adb shell date +'%m-%d %H:%M:%S.000'").strip()
    sh(f"adb shell \"am start -n {pkg}/{act} --ei open_tab 1 --es prefill_prompt '{text}'\"")
    tx=""
    for i in range(tries):
        time.sleep(1.5); anr_guard(f"{tag}{i}")
        tx=texts(dump(f"{tag}_wait"))
        if any(w in tx for w in want): return round(time.time()-t0,1), tx, True
        fr=sh("adb shell dumpsys window | grep -m1 mCurrentFocus")
        if "Chooser" in fr or "Resolver" in fr:   # the local share opened Android's share sheet (no Telegram on the emulator)
            shot(f"{tag}_chooser"); sh("adb shell input keyevent KEYCODE_BACK"); time.sleep(1.5)
            return round(time.time()-t0,1), "share sheet opened :: "+fr.strip(), True
        # v14.3.5: slow emulator — the share sheet can open and close between two polls; the app's own diag line proves it
        if diag and i % 3 == 2:
            hit=[l for l in sh(f"adb logcat -d -s DexDiag:W -T '{since}'").splitlines() if re.search(diag, l)]
            if hit:
                sh("adb shell input keyevent KEYCODE_BACK"); time.sleep(1.5)
                return round(time.time()-t0,1), "diag :: "+hit[-1][-160:], True
    return round(time.time()-t0,1), tx, False

TIME_RE = re.compile(r"[0-9۰-۹]{1,2}\s*[:：]\s*[0-9۰-۹]{2}")
for tag, q in [("F5a","ساعت چنده"), ("F5b","what time is it")]:
    t0=time.time(); sh(f"adb shell \"am start -n {pkg}/{act} --ei open_tab 1 --es prefill_prompt '{q}'\"")
    tx=""; ok=False
    for i in range(20):
        time.sleep(1.5); anr_guard(f"{tag}{i}")
        tx=texts(dump(f"{tag}_wait"))
        rest=tx.replace(q,"")
        if q in tx and TIME_RE.search(rest) and not any(k in rest for k in ["API_KEY","کلید API","API key"]): ok=True; break
    dt=round(time.time()-t0,1); shot(tag)
    result(f"{tag} local-first: '{q}' answered on the phone (no AI)", alive() and ok, f"t={dt}s :: {tx[-260:]}")

dt,tx,ok=chat_prompt("F6", "اینو برای علی تو تلگرام بفرست",
    ["هنوز جوابی نیست","آخرین جواب پرسی","no reply to send yet","Purrsi's last reply"], diag=r"\[PHONE\] cmd SHARE")
shot("F6_send_this")
result("F6 'اینو برای علی بفرست' handled locally as SHARE TEXT (no AI agent run)", alive() and ok, f"t={dt}s :: {tx[-260:]}")

dt,tx,ok=chat_prompt("F7", "send this to Ali on WhatsApp", ["no reply to send yet","Purrsi's last reply","هنوز جوابی نیست","آخرین جواب پرسی"], diag=r"\[PHONE\] cmd SHARE")
shot("F7_send_this_en")
result("F7 'send this to Ali on WhatsApp' handled locally", alive() and ok, f"t={dt}s :: {tx[-260:]}")

# v14.3.5 — phase 1 of the assistant-gap upgrades (all answered ON THE PHONE; work with the fake key)
dt,tx,ok=chat_prompt("F8", "علی چی گفت؟", ["دسترسی اعلان","ندیدم","آخرین پیام","notification access","haven't seen"])
shot("F8_person")
result("F8 'علی چی گفت؟' answered locally from the notification store (no AI)", alive() and ok, f"t={dt}s :: {tx[-260:]}")

dt,tx,ok=chat_prompt("F9", "یادت باشه اینو", ["در یادداشت‌ها ذخیره شد","Saved","to Notes"])
shot("F9_remember_this")
mem_junk = "«اینو»" in tx or "حافظه ذخیره شد: «اینو" in tx
result("F9 'یادت باشه اینو' -> a note of Purrsi's last reply, never the memory fact «اینو»", alive() and ok and not mem_junk, f"t={dt}s :: {tx[-260:]}")

sh(f"adb shell pm grant {pkg} android.permission.CAMERA")
sh(f"adb shell \"am start -n {pkg}/{act} --ei open_tab 1 --es prefill_prompt 'با دوربین ببین'\"")
cam=False; fr=""
for i in range(24):
    time.sleep(1.5); anr_guard(f"F10_{i}")
    fr=sh("adb shell dumpsys window | grep -m1 mCurrentFocus")
    if "DexLiveCameraActivity" in fr: cam=True; break
time.sleep(4); shot("F10_live_camera"); cam_tx=" | ".join(sorted({n["t"] for n in nodes(dump("F10_cam")) if n["t"].strip()}))[:300]
sh("adb shell input keyevent KEYCODE_BACK"); time.sleep(2)
result("F10 'با دوربین ببین' opens the live camera (local), closes cleanly, no crash", alive() and cam, f"focus={fr.strip()} :: {cam_tx}")

dt,tx,ok=chat_prompt("F11", "اسکرین شات رو برای علی بفرست", ["اسکرین‌شاتی پیدا نکردم","No screenshots","عکس‌ها و فایل‌ها","photos & files","اسکرین‌شات آخر","your last screenshot"])
shot("F11_share_shot")
result("F11 'اسکرین شات رو برای علی بفرست' stays local (no 'آخرین' needed, no agent run)", alive() and ok, f"t={dt}s :: {tx[-260:]}")

# v14.3.5 phase 2
dt,tx,ok=chat_prompt("F12", "امروز کی پیام داده؟", ["دسترسی اعلان","پیام داده","پیامی","notification access"])
shot("F12_who_wrote")
result("F12 'امروز کی پیام داده؟' (widget button prompt) answered locally", alive() and ok, f"t={dt}s :: {tx[-200:]}")

clr=find(dump("F13_pre"), "پاک کردن", "Clear")
if clr: tap(clr); time.sleep(2)
r13=dump("F13_chips"); t13=" | ".join(n["t"] for n in nodes(r13) if n["t"].strip() and n["pkg"]==pkg)
shot("F13_suggest_chips")
result("F13 empty chat shows context suggestion chips (camera chip present)", alive() and clr is not None and ("با دوربین ببین" in t13 or "Live camera" in t13), t13[:300])
chip=next((n for n in nodes(r13) if "وضعیت باتری" in n["t"] or n["t"].endswith("Battery")), None)
if chip:
    tap(chip); time.sleep(6); t14=texts(dump("F14_chip_tap"))
    result("F14 tapping a suggestion chip sends it (battery answered)", alive() and ("باتری" in t14 or "٪" in t14 or "%" in t14), t14[-200:])
else:
    result("F14 tapping a suggestion chip sends it (battery answered)", False, "battery chip not found")

with open(f"{out}/functional.txt","w") as f:
    for n,ok,d in R: f.write(f"{'PASS' if ok else 'FAIL'} | {n} | {d}\n")
PY

fi # func

if want stress || want crawl; then
# ---------- phase 2: UI crawler (tap every clickable node, 2 levels) ----------
log "PHASE 2 UI crawl"
want func || { record rec1_coldstart_crawl; launch; sleep 10; }
python3 - "$OUT" "$PKG" "$ACT" <<'PY'
import subprocess, re, sys, time, os, xml.etree.ElementTree as ET
out, pkg, act = sys.argv[1:4]
def sh(c): return subprocess.run(c, shell=True, capture_output=True, text=True).stdout
def tl(m):
    line = time.strftime("[%H:%M:%S] ") + m
    print(line); open(f"{out}/timeline.txt","a").write(line+"\n")
def dump(tag):
    sh("adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml %s/ui/%s.xml >/dev/null 2>&1" % (out, tag))
    try: return ET.parse(f"{out}/ui/{tag}.xml").getroot()
    except Exception: return None
def clickables(root):
    res=[]
    if root is None: return res
    for n in root.iter("node"):
        if n.get("package")!=pkg: continue
        if n.get("clickable")!="true" and n.get("long-clickable")!="true": continue
        m=re.findall(r"\d+", n.get("bounds",""))
        if len(m)!=4: continue
        x1,y1,x2,y2=map(int,m)
        if x2-x1<8 or y2-y1<8: continue
        label=(n.get("text") or n.get("content-desc") or n.get("resource-id") or "").strip()[:40]
        res.append(((x1+x2)//2,(y1+y2)//2,label))
    return res
def alive(): return sh(f"adb shell pidof {pkg}").strip()!=""
def in_app(): return pkg in sh("adb shell dumpsys window | grep -m1 mCurrentFocus")
def relaunch(): sh(f"adb shell am start -W -n {pkg}/{act}"); time.sleep(3)
shots=0; deaths=0; seen=set()
CRAWL_DEADLINE = time.time() + int(os.environ.get("QA_CRAWL_SECS", "600"))
def visit(depth, path):
    global shots, deaths
    root=dump(f"d{depth}_{len(seen)}")
    items=clickables(root)
    tl(f"depth {depth} '{path}': {len(items)} clickable")
    for (x,y,label) in items[:45]:
        if time.time() > CRAWL_DEADLINE: tl("  crawl time budget used up"); return   # v14.3.4: keep the job inside its time limit
        key=(depth,label or f"{x},{y}")
        if key in seen: continue
        seen.add(key)
        sh(f"adb shell input tap {x} {y}"); time.sleep(2.2)
        r2=dump("anrchk")
        if r2 is not None and any("isn't responding" in (n.get("text") or "") for n in r2.iter("node")):
            for n in r2.iter("node"):
                if (n.get("text") or "") in ("Wait",):
                    m=re.findall(r"\d+", n.get("bounds","")); 
                    if len(m)==4:
                        x1,y1,x2,y2=map(int,m); sh(f"adb shell input tap {(x1+x2)//2} {(y1+y2)//2}"); tl(f"  ANR dialog after '{label}' -> Wait"); time.sleep(2)
        shots+=1
        sh("adb shell input keyevent KEYCODE_WAKEUP"); time.sleep(0.3)   # a sleeping display captures black
        sh(f"adb exec-out screencap -p > {out}/shots/crawl_{shots:03d}.png")
        if not alive():
            deaths+=1; tl(f"!!! APP DIED after tapping '{label}' at {x},{y} (path {path})")
            relaunch(); continue
        if not in_app():
            tl(f"  left app after '{label}' -> back"); sh("adb shell input keyevent KEYCODE_BACK"); time.sleep(1.5)
            if not in_app(): relaunch()
            continue
        if depth < 1:
            visit(depth+1, f"{path}>{label}")
            sh("adb shell input keyevent KEYCODE_BACK"); time.sleep(1.5)
            if not in_app(): relaunch()
visit(0, "main")
tl(f"crawl done: taps={shots} deaths={deaths}")
open(f"{out}/crawl_result.txt","w").write(f"taps={shots}\ndeaths={deaths}\n")
PY
shot 02_after_crawl

fi # crawl

if want stress || want soak; then
# ---------- phase 3: soak (random-crash hunt; floating pet should be alive) ----------
log "PHASE 3 soak ${SOAK_SECS}s (home screen, overlay pet running if summoned)"
[ -z "$(apppid)" ] && { launch; sleep 8; }   # soak-only suite: the app has not been opened yet
adb shell dumpsys activity services "$PKG" > "$OUT/services_before_soak.txt" 2>&1
adb shell input keyevent KEYCODE_HOME
sleep 2
record rec2_soak
END=$(( $(date +%s) + SOAK_SECS )); i=0
while [ "$(date +%s)" -lt "$END" ]; do
  sleep 10; i=$((i+1)); cpu
  if [ -z "$(apppid)" ]; then log "!!! APP PROCESS GONE during soak (t=$((i*10))s)"; shot "soak_dead_$i"; launch; sleep 5; adb shell input keyevent KEYCODE_HOME; fi
  [ $((i % 6)) -eq 0 ] && shot "soak_$i"
done
adb shell dumpsys gfxinfo "$PKG" > "$OUT/gfxinfo_after_soak.txt" 2>&1

# ---------- phase 4: monkey ----------
log "PHASE 4 monkey $MONKEY_EVENTS events"
launch; sleep 3
record rec3_monkey
adb shell monkey -p "$PKG" -s 4242 --throttle 120 --pct-syskeys 0 --pct-appswitch 2 \
  --ignore-security-exceptions -v -v "$MONKEY_EVENTS" > "$OUT/monkey.txt" 2>&1
grep -E "CRASH|ANR|Monkey aborted|Events injected" "$OUT/monkey.txt" | tee -a "$TL"
sleep 5; shot 03_after_monkey
fi # soak

# ---------- v14.3.6: visual QA on a real-GPU image (google_apis) ----------
if want visual; then
  log "PHASE V visual: app pages (classic + Nothing skin + large font)"
  python3 tools/visual_qa.py "$OUT" "$PKG" "$ACT" app
fi
if want visualo; then
  log "PHASE V visual: floating Purrsi + Dynamic Island"
  record rec4_overlay
  python3 tools/visual_qa.py "$OUT" "$PKG" "$ACT" overlay
fi

# ---------- collect ----------
log "COLLECT"
sleep 3
for f in rec1_coldstart_crawl rec2_soak rec3_monkey rec4_overlay; do adb pull "/sdcard/$f.mp4" "$OUT/" >/dev/null 2>&1; done
kill $LOGCAT_PID 2>/dev/null
adb logcat -b crash -d > "$OUT/logcat_crash_buffer.txt" 2>&1
adb shell dumpsys meminfo "$PKG" > "$OUT/meminfo.txt" 2>&1
adb shell "ls /data/anr/" > "$OUT/anr_list.txt" 2>&1
mkdir -p "$OUT/anr" "$OUT/tombstones" "$OUT/prefs"
adb pull /data/anr/ "$OUT/anr/" >/dev/null 2>&1
adb pull /data/tombstones/ "$OUT/tombstones/" >/dev/null 2>&1
adb pull "/data/data/$PKG/shared_prefs/" "$OUT/prefs/" >/dev/null 2>&1

L="$OUT/logcat_full.txt"
{
  echo "# QA summary — API $API · suite $SUITE"
  echo
  echo "| metric | value |"; echo "|---|---|"
  echo "| FATAL EXCEPTION (app) | $(grep -c "FATAL EXCEPTION" "$OUT/logcat_crash_buffer.txt") |"
  echo "| process deaths | $(grep -cE "Process $PKG \(pid [0-9]+\) has died|Force stopping $PKG|Kill.*$PKG" "$L") |"
  echo "| ANR | $(grep -cE "ANR in $PKG" "$L") |"
  echo "| functional FAIL | $(grep -c '^FAIL' "$OUT/functional.txt" 2>/dev/null) / $(wc -l < "$OUT/functional.txt" 2>/dev/null) |"
  echo "| app main-thread 'Slow UI thread' (idle gfx) | $(grep -m1 'Number Slow UI thread' "$OUT/gfxinfo_main_idle.txt" | grep -oE '[0-9]+$') |"
  echo "| native crash (tombstone) | $(ls "$OUT/tombstones" 2>/dev/null | wc -l) |"
  echo "| Choreographer skipped-frames warnings | $(grep -c "Skipped [0-9]* frames" "$L") |"
  echo "| max skipped frames | $(grep -oE "Skipped [0-9]+ frames" "$L" | grep -oE "[0-9]+" | sort -n | tail -1) |"
  echo "| StrictMode/LeakCanary-ish 'leak' lines | $(grep -ci "leak" "$L") |"
  echo "| crawl | $(tr '\n' ' ' < "$OUT/crawl_result.txt" 2>/dev/null) |"
  echo
  echo "## Baseline Profile"; echo '```'; cat "$OUT/baseline_profile.txt" 2>/dev/null; echo '```'
  echo "## A/B idle performance"; cat "$OUT/perf_ab.md"; echo
  echo "## Functional tests"; echo '```'; cat "$OUT/functional.txt" 2>/dev/null; echo '```'
  echo "## Crash buffer"; echo '```'; head -150 "$OUT/logcat_crash_buffer.txt"; echo '```'
  echo "## Exceptions logged by app (top 25 distinct)"; echo '```'
  grep -E "Exception|Error" "$L" | grep -iE "purrsi|notch|AndroidRuntime" | sed -E 's/^.{31}//' | sort | uniq -c | sort -rn | head -25
  echo '```'
  echo "## Jank (main idle)"; echo '```'; grep -E "Total frames|Janky frames|50th|90th|95th|99th|Slow UI|Slow bitmap|Slow issue|Frame deadline" "$OUT/gfxinfo_main_idle.txt" | head -12; echo '```'
  echo "## Jank (after soak)"; echo '```'; grep -E "Total frames|Janky frames|90th|99th" "$OUT/gfxinfo_after_soak.txt" | head -6; echo '```'
  echo "## CPU samples (app)"; echo '```'; head -40 "$OUT/cpu_samples.txt"; echo '```'
  echo "## Timeline"; echo '```'; cat "$TL"; echo '```'
} > "$OUT/SUMMARY.md"
log "done"
exit 0
