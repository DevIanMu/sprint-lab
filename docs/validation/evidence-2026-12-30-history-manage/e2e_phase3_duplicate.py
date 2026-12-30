import subprocess, time, re, json, os, sqlite3, tempfile
import xml.etree.ElementTree as ET

ADB = r'C:\Users\youyu\.android-app-building\toolchain\sdk\platform-tools\adb.exe'
SERIAL = '10ADBX01L30024E'
EV = r'D:\Projects\sprint\docs\validation\evidence-2026-12-30-history-manage'
SRC_ID = '54b68f5a-862a-4705-b6bb-99f478ec4f33'
SRC_PREFIX = '54b68f5a'

def adb(args, timeout=60):
    return subprocess.run([ADB, '-s', SERIAL] + [str(a) for a in args], capture_output=True, timeout=timeout).stdout

def shell(cmd, timeout=30):
    return adb(['shell', cmd], timeout=timeout).decode('utf-8', errors='replace')

def tap(x, y):
    shell(f'input tap {int(x)} {int(y)}')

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
            'cls': n.get('class') or '',
            'clickable': n.get('clickable') == 'true',
            'x1': b[0], 'y1': b[1], 'x2': b[2], 'y2': b[3],
            'cx': (b[0] + b[2]) / 2, 'cy': (b[1] + b[3]) / 2,
        })
    return nodes

def clickable_for(m, nodes):
    if m['clickable']:
        return m
    best = None
    for n in nodes:
        if n['clickable'] and n['x1'] - 2 <= m['cx'] <= n['x2'] + 2 and n['y1'] - 2 <= m['cy'] <= n['y2'] + 2:
            area = (n['x2'] - n['x1']) * (n['y2'] - n['y1'])
            if best is None or area < best[0]:
                best = (area, n)
    return best[1] if best else m

def tap_text(text, exact=True, max_wait=15):
    t0 = time.time()
    while time.time() - t0 < max_wait:
        nodes = dump()
        ms = [n for n in nodes if (n['text'] == text if exact else text in n['text'])]
        if ms:
            c = clickable_for(ms[-1], nodes)
            tap(c['cx'], c['cy'])
            time.sleep(1.2)
            return True
        time.sleep(1)
    raise RuntimeError(f'tap_text failed: {text}; visible={[n["text"] for n in dump() if n["text"]][:40]}')

def screenshot(name):
    open(os.path.join(EV, name), 'wb').write(adb(['exec-out', 'screencap', '-p']))

def save_xml(name):
    shell('uiautomator dump /sdcard/ui.xml >/dev/null')
    open(os.path.join(EV, name), 'wb').write(adb(['exec-out', 'cat', '/sdcard/ui.xml']))

def db_rows():
    tmp = tempfile.mkdtemp(prefix='sprint_dup_db_')
    for suffix in ['', '-wal', '-shm']:
        open(os.path.join(tmp, 'sprint.db' + suffix), 'wb').write(adb(['exec-out', 'run-as', 'com.sprint', 'cat', f'databases/sprint.db{suffix}']))
    con = sqlite3.connect(os.path.join(tmp, 'sprint.db'))
    cols = [d[0] for d in con.execute('SELECT * FROM records LIMIT 1').description]
    rows = [dict(zip(cols, r)) for r in con.execute('SELECT * FROM records').fetchall()]
    con.close()
    return rows

def staging_ls():
    return shell('run-as com.sprint ls files/import_staging').strip()

def open_picker_and_select_223():
    nodes_now = dump()
    if not any(n['text'] in ('请选择1项文件', '完成') for n in nodes_now):
        tap_text('导入视频', exact=True)
        time.sleep(4)
    # find duration badge nodes sorted by y then x, pick one whose selection size says 2.23 MB
    for attempt in range(6):
        nodes = dump()
        badges = [n for n in nodes if re.fullmatch(r'\d{2}:\d{2}', n['text']) and n['cy'] < 2500]
        badges.sort(key=lambda n: (n['y1'], n['x1']))
        if not badges:
            screenshot(f'phase3_picker_no_badges_{attempt}.png')
            raise RuntimeError('no duration badges in picker; texts=' + str([n['text'] for n in nodes if n['text']][:40]))
        # cycle candidates on retry
        b = badges[min(attempt, len(badges) - 1)]
        tap(b['cx'], b['cy'] - 80)
        time.sleep(1.5)
        after = dump()
        foot_texts = [n['text'] for n in after if n['text'].startswith('共') and 'MB' in n['text']]
        print(f'attempt {attempt} bottom texts:', foot_texts)
        if any('2.23' in t or '2.2 MB' in t for t in foot_texts):
            tap_text('完成', exact=True)
            return True
        # deselect before next candidate
        tap(b['cx'], b['cy'] - 80)
        time.sleep(1.0)
    raise RuntimeError('could not select 2.23 MB source video tile in SAF picker')

for _ in range(3):
    cur_texts = [n['text'] for n in dump() if n['text']]
    if '请选择1项文件' in cur_texts or any(t.startswith('共') and 'MB' in t for t in cur_texts):
        shell('input keyevent 4')
        time.sleep(1.5)
    else:
        break

baseline_rows = db_rows()
baseline_ids = {r['id'] for r in baseline_rows}
print('baseline count:', len(baseline_rows))

# go Home via bottom tab 测速
if not any(n['text'] == '导入视频' for n in dump()):
    tap_text('测速', exact=True)
    time.sleep(2)
time.sleep(2)
tap_text('导入视频', exact=True)
time.sleep(4)
open_picker_and_select_223()

# wait duplicate dialog
t0 = time.time()
while time.time() - t0 < 35:
    nodes = dump()
    if any('该视频已经有记录了' in n['text'] for n in nodes):
        break
    time.sleep(1.5)
else:
    screenshot('phase3_error_no_dup_dialog.png')
    save_xml('phase3_error_no_dup_dialog.xml')
    raise SystemExit('duplicate dialog did not appear; visible=' + str([n['text'] for n in dump() if n['text']][:40]))

time.sleep(1)
screenshot('phase3_duplicate_dialog.png')
save_xml('phase3_duplicate_dialog.xml')
nodes = dump()
texts_all = '\n'.join(n['text'] for n in nodes if n['text'])
assert SRC_PREFIX in texts_all, f'expected record prefix {SRC_PREFIX} in dialog, got:\n{texts_all}'
assert '是否需要重新复核已有记录？' in texts_all
assert len(db_rows()) == len(baseline_rows), 'DB changed before dialog action!'
print('dialog matched expected record 54b68f5a')

# Action 1: Cancel
tap_text('取消', exact=True)
time.sleep(2)
assert len(db_rows()) == len(baseline_rows)
st1 = staging_ls()
print('staging after cancel:', repr(st1))
assert not st1 or 'No such file' in st1 or 'import_' not in st1

# Round 2: import -> Re-review existing
open_picker_and_select_223()
t0 = time.time()
while time.time() - t0 < 35:
    if any('该视频已经有记录了' in n['text'] for n in dump()):
        break
    time.sleep(1.5)
else:
    raise SystemExit('second duplicate dialog did not appear')
tap_text('复核已有记录', exact=True)

t0 = time.time()
while time.time() - t0 < 40:
    nodes = dump()
    if any('关键帧复核' in n['text'] for n in nodes):
        break
    time.sleep(2)
else:
    screenshot('phase3_error_no_review_screen.png')
    save_xml('phase3_error_no_review_screen.xml')
    raise SystemExit('Review screen did not open from duplicate dialog')

time.sleep(3)
screenshot('phase3_dup_to_review_screen.png')
after_rev_rows = db_rows()
assert len(after_rev_rows) == len(baseline_rows), 're-review navigation changed DB row count'
row_54 = [r for r in after_rev_rows if r['id'] == SRC_ID][0]
base_54 = [r for r in baseline_rows if r['id'] == SRC_ID][0]
assert row_54['startUs'] == base_54['startUs'] and row_54['finishUs'] == base_54['finishUs'] and row_54['updatedAtEpochMs'] == base_54['updatedAtEpochMs'], 'opening review changed row before confirm'
st2 = staging_ls()
print('staging after dup->review (Case A discard):', repr(st2))
assert 'import_' not in st2

# Back to Home from ReviewScreen
shell('input keyevent 4')
time.sleep(3)
if not any(n['text'] == '导入视频' for n in dump()):
    shell('input keyevent 4')
    time.sleep(2)
assert any(n['text'] == '导入视频' for n in dump()), f'Back from Review did not reach Home; texts={[n["text"] for n in dump() if n["text"]][:30]}'

# Round 3: import -> Import anyway -> ImportSetup + new INCOMPLETE draft
open_picker_and_select_223()
t0 = time.time()
while time.time() - t0 < 35:
    if any('该视频已经有记录了' in n['text'] for n in dump()):
        break
    time.sleep(1.5)
else:
    raise SystemExit('third duplicate dialog did not appear')
tap_text('仍作为新记录导入', exact=True)

# wait for ImportSetup: landscape and top/bottom text from workspace
t0 = time.time()
while time.time() - t0 < 40:
    nodes = dump()
    all_t = '\n'.join(n['text'] for n in nodes if n['text'])
    if '点脚' in all_t or '拖动门线' in all_t or '导入视频首帧' in all_t or '参考帧' in all_t or '门线' in all_t and any(n['x2'] - n['x1'] > 0 and n['cy'] < 80 for n in nodes):
        # verify landscape via any wide bounds or db new row
        pass
    after_rows = db_rows()
    new_ids = [r['id'] for r in after_rows if r['id'] not in baseline_ids]
    if new_ids:
        break
    time.sleep(1.5)
after_rows = db_rows()
new_ids = [r['id'] for r in after_rows if r['id'] not in baseline_ids]
assert len(new_ids) == 1, f'expected exactly 1 new draft row from Import Anyway, got {new_ids}'
new_row = [r for r in after_rows if r['id'] == new_ids[0]][0]
print('new draft from Import Anyway:', new_row['id'], new_row['status'], new_row['createdAtEpochMs'])
assert new_row['status'] == 'INCOMPLETE'
assert new_row['createdAtEpochMs'] == base_54['createdAtEpochMs'], f'createdAtEpochMs should preserve video time {base_54["createdAtEpochMs"]}, got {new_row["createdAtEpochMs"]}'
screenshot('phase3_import_anyway_to_setup.png')
save_xml('phase3_import_anyway_to_setup.xml')

result = {
    'baselineCount': len(baseline_rows),
    'cancelKeptCount': len(baseline_rows),
    'dupDialogMatchedRecordPrefix': SRC_PREFIX,
    'reviewEntryOpenedReviewScreen': True,
    'reviewEntryKeptDbUnchangedAndCleanedStaging': True,
    'importAnywayCreatedDraftId': new_row['id'],
    'importAnywayDraftStatus': new_row['status'],
    'importAnywayPreservedVideoCreatedAtEpochMs': new_row['createdAtEpochMs'],
    'newDraftVideoPath': new_row['videoUri'],
}
open(os.path.join(EV, 'phase3_duplicate_result.json'), 'w', encoding='utf-8').write(json.dumps(result, ensure_ascii=False, indent=2))
print('PHASE3 PASS')
