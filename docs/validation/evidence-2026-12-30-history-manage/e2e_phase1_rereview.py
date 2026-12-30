import subprocess, time, re, json, os, sqlite3, tempfile, hashlib
import xml.etree.ElementTree as ET

ADB = r'C:\Users\youyu\.android-app-building\toolchain\sdk\platform-tools\adb.exe'
SERIAL = '10ADBX01L30024E'
EV = r'D:\Projects\sprint\docs\validation\evidence-2026-12-30-history-manage'
TARGET_ID = 'e8bd8fb6-3379-4c96-a6b5-0ca70caf22f9'
os.makedirs(EV, exist_ok=True)

def adb(args, timeout=60):
    return subprocess.run([ADB, '-s', SERIAL] + [str(a) for a in args], capture_output=True, timeout=timeout).stdout

def shell(cmd, timeout=30):
    return adb(['shell', cmd], timeout=timeout).decode('utf-8', errors='replace')

def tap(x, y):
    shell(f'input tap {int(x)} {int(y)}')

def tap_text(substr, exact=False, max_wait=15, pick_last=False):
    t0 = time.time()
    while time.time() - t0 < max_wait:
        nodes = dump()
        matches = [n for n in nodes if (n['text'] == substr if exact else substr in n['text'] or substr in n['desc'])]
        if matches:
            m = matches[-1] if pick_last else matches[0]
            n = clickable_for(m, nodes)
            tap(n['cx'], n['cy'])
            time.sleep(1.2)
            return m
        time.sleep(1.0)
    raise RuntimeError(f'tap_text timeout: {substr}; visible={[n["text"] for n in dump() if n["text"]][:50]}')

def clickable_for(m, nodes):
    if m['clickable']:
        return m
    best = None
    for n in nodes:
        if not n['clickable']:
            continue
        if n['x1'] - 2 <= m['cx'] <= n['x2'] + 2 and n['y1'] - 2 <= m['cy'] <= n['y2'] + 2:
            area = (n['x2'] - n['x1']) * (n['y2'] - n['y1'])
            if best is None or area < best[0]:
                best = (area, n)
    return best[1] if best else m

def dump():
    shell('uiautomator dump /sdcard/ui.xml >/dev/null')
    raw = adb(['exec-out', 'cat', '/sdcard/ui.xml'])
    root = ET.fromstring(raw)
    nodes = []
    for n in root.iter('node'):
        b = [int(x) for x in re.findall(r'-?\d+', n.get('bounds', '0,0,0,0'))]
        if len(b) < 4:
            b = [0, 0, 0, 0]
        nodes.append({
            'text': n.get('text') or '',
            'desc': n.get('content-desc') or '',
            'clickable': n.get('clickable') == 'true',
            'enabled': n.get('enabled') == 'true',
            'x1': b[0], 'y1': b[1], 'x2': b[2], 'y2': b[3],
            'cx': (b[0] + b[2]) / 2, 'cy': (b[1] + b[3]) / 2,
        })
    return nodes

def find_enabled_text(substr):
    for n in dump():
        if substr in n['text'] or substr in n['desc']:
            c = clickable_for(n, dump())
            if c['enabled']:
                return True
    return False

def screenshot(name):
    raw = adb(['exec-out', 'screencap', '-p'])
    with open(os.path.join(EV, name), 'wb') as f:
        f.write(raw)

def save_xml(name):
    shell('uiautomator dump /sdcard/ui.xml >/dev/null')
    raw = adb(['exec-out', 'cat', '/sdcard/ui.xml'])
    with open(os.path.join(EV, name), 'wb') as f:
        f.write(raw)

def db_rows():
    tmp = tempfile.mkdtemp(prefix='sprint_e2e_db_')
    for suffix in ['', '-wal', '-shm']:
        open(os.path.join(tmp, 'sprint.db' + suffix), 'wb').write(adb(['exec-out', 'run-as', 'com.sprint', 'cat', f'databases/sprint.db{suffix}']))
    con = sqlite3.connect(os.path.join(tmp, 'sprint.db'))
    cols = [d[0] for d in con.execute('SELECT * FROM records LIMIT 1').description]
    rows = [dict(zip(cols, r)) for r in con.execute('SELECT * FROM records').fetchall()]
    con.close()
    return rows

def video_info(vid):
    out = shell(f'run-as com.sprint sha256sum files/videos/{vid}.mp4; ls -l files/videos/{vid}.mp4')
    return out.strip()

shell('input keyevent KEYCODE_WAKEUP')
shell('wm dismiss-keyguard')
shell('am force-stop com.sprint')
time.sleep(1)
shell('am start -n com.sprint/.MainActivity')
time.sleep(4)
tap_text('记录', exact=True, max_wait=10, pick_last=True)
time.sleep(2)

# find 5.56 row on history list: scroll back to top first, then step down
for _ in range(8):
    shell('input swipe 630 900 630 2300 350')
    time.sleep(0.5)
found = False
for _ in range(20):
    nodes = dump()
    vals = [n for n in nodes if 'm/s' in n['text'] and '5.56' in n['text'].replace('\xa0', '')]
    if vals and 250 < vals[0]['cy'] < 2500:
        v = vals[0]
        c = clickable_for(v, nodes)
        tap(c['cx'], c['cy'])
        found = True
        break
    shell('input swipe 630 2000 630 1200 350')
    time.sleep(0.7)
if not found:
    screenshot('phase1_error_no_556.png')
    raise SystemExit('5.56 history row not found')

time.sleep(2)
re_tapped = False
for _ in range(14):
    nodes = dump()
    m = [n for n in nodes if n['text'] == '重新复核（校准起终点）']
    if m and 150 < m[0]['cy'] < 2600:
        c = clickable_for(m[0], nodes)
        tap(c['cx'], c['cy'])
        re_tapped = True
        break
    shell('input swipe 630 2200 630 950 350')
    time.sleep(0.8)
if not re_tapped:
    screenshot('phase1_error_re_button_missing.png')
    save_xml('phase1_error_re_button_missing.xml')
    raise SystemExit('historyReReviewButton not found on detail page')

# Wait for review screen and set-start enabled
t0 = time.time()
while time.time() - t0 < 60:
    nodes = dump()
    if any('关键帧复核' in n['text'] for n in nodes):
        set_start = [n for n in nodes if '设为起点' in n['text']]
        if set_start:
            c = clickable_for(set_start[0], nodes)
            if c['enabled']:
                break
    time.sleep(2)
else:
    screenshot('phase1_error_review_not_ready.png')
    save_xml('phase1_error_review_not_ready.xml')
    raise SystemExit('Review screen setStart not ready within 60s')

before_rows = db_rows()
before_rec = [r for r in before_rows if r['id'] == TARGET_ID][0]
print('BEFORE:', {k: before_rec[k] for k in ('startUs', 'finishUs', 'speedMps', 'reviewed', 'updatedAtEpochMs', 'autoStartUs')})
screenshot('phase1_review_before.png')
save_xml('phase1_review_before.xml')

# tap next frame once (find button label 后一帧)
tap_text('后一帧', max_wait=10)
time.sleep(5)
# wait for setStart enabled again after frame decode
for _ in range(30):
    nodes = dump()
    ss = [n for n in nodes if '设为起点' in n['text']]
    if ss and clickable_for(ss[0], nodes)['enabled']:
        break
    time.sleep(2)
else:
    raise SystemExit('setStart never re-enabled after next frame')

tap_text('设为起点', exact=False, max_wait=10)
time.sleep(1.5)
tap_text('确认复核结果', exact=True, max_wait=10)

# wait return to detail
t0 = time.time()
while time.time() - t0 < 30:
    nodes = dump()
    if any('记录详情与原始证据' in n['text'] for n in nodes):
        break
    time.sleep(1.5)
else:
    screenshot('phase1_error_after_confirm_not_detail.png')
    save_xml('phase1_error_after_confirm_not_detail.xml')
    raise SystemExit('Did not return to HistoryDetail after confirm')

time.sleep(2)
after_rows = db_rows()
after_rec = [r for r in after_rows if r['id'] == TARGET_ID][0]
print('AFTER:', {k: after_rec[k] for k in ('startUs', 'finishUs', 'speedMps', 'reviewed', 'updatedAtEpochMs', 'autoStartUs')})
assert len(after_rows) == len(before_rows), f'record count changed {len(before_rows)} -> {len(after_rows)}'
assert after_rec['startUs'] != before_rec['startUs'], 'startUs did not change'
assert after_rec['startUs'] < after_rec['finishUs'] and after_rec['startUs'] >= 0
expected_speed = 5.0 / ((after_rec['finishUs'] - after_rec['startUs']) / 1_000_000.0)
assert abs(after_rec['speedMps'] - expected_speed) < 1e-4, f'speed mismatch {after_rec["speedMps"]} vs {expected_speed}'
assert after_rec['reviewed'] == 1
assert after_rec['updatedAtEpochMs'] > before_rec['updatedAtEpochMs']
assert after_rec['createdAtEpochMs'] == before_rec['createdAtEpochMs']
assert after_rec['autoStartUs'] == before_rec['autoStartUs']
assert after_rec['target'] == before_rec['target'] and after_rec['runUpCm'] == before_rec['runUpCm'] and after_rec['distanceMm'] == before_rec['distanceMm']
screenshot('phase1_detail_after_rereview.png')
save_xml('phase1_detail_after_rereview.xml')

summary = {
    'targetRecordId': TARGET_ID,
    'before': {k: before_rec[k] for k in ('startUs', 'finishUs', 'speedMps', 'reviewed', 'updatedAtEpochMs', 'autoStartUs', 'autoFinishUs', 'createdAtEpochMs')},
    'after': {k: after_rec[k] for k in ('startUs', 'finishUs', 'speedMps', 'reviewed', 'updatedAtEpochMs', 'autoStartUs', 'autoFinishUs', 'createdAtEpochMs')},
    'recordCountBefore': len(before_rows),
    'recordCountAfter': len(after_rows),
    'videoSha256After': video_info(TARGET_ID),
}
open(os.path.join(EV, 'phase1_rereview_result.json'), 'w', encoding='utf-8').write(json.dumps(summary, ensure_ascii=False, indent=2))
print('PHASE1 PASS')
