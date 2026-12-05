# -*- coding: utf-8 -*-
"""v4.3 验证：编辑按钮可打开、分类选项、翻页、排产确认页产线/日期、AI 日志面板。"""
import base64
import json
import os
import subprocess
import sys
import time
import urllib.request

import websocket

EDGE = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"
PROFILE = os.path.join(os.environ.get("TEMP", "/tmp"), "erp_cdp_profile_v43")
DEBUG_PORT = 9346
FRONTEND = "http://127.0.0.1:5173/"
TOKEN = open("/tmp/erp_token.txt").read().strip() if os.path.exists("/tmp/erp_token.txt") else (sys.argv[1] if len(sys.argv) > 1 else "")
SHOT = os.path.join(os.environ.get("TEMP", "/tmp"), "v43_verify.png")

proc = None
results = []
try:
    proc = subprocess.Popen([EDGE, "--headless=new", "--disable-gpu", "--no-sandbox",
           "--remote-debugging-port=%d" % DEBUG_PORT, "--user-data-dir=" + PROFILE,
           "--window-size=1600,1000", "about:blank"],
          stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    pages = []
    for _ in range(40):
        try:
            with urllib.request.urlopen("http://127.0.0.1:%d/json" % DEBUG_PORT, timeout=2) as r:
                pages = json.loads(r.read().decode())
                if pages: break
        except Exception:
            time.sleep(0.5)
    pages = [p for p in pages if p.get("type") == "page" and "webSocketDebuggerUrl" in p]
    if not pages:
        print("FAIL 无法连接 Edge"); sys.exit(1)
    ws = websocket.create_connection(pages[0]["webSocketDebuggerUrl"], timeout=30)
    seq = [0]
    js_errors = []

    def cdp(method, params=None, timeout=30):
        seq[0] += 1; mid = seq[0]
        ws.send(json.dumps({"id": mid, "method": method, "params": params or {}}))
        ws.settimeout(timeout)
        while True:
            msg = json.loads(ws.recv())
            if msg.get("method") == "Runtime.exceptionThrown":
                js_errors.append(msg["params"]["exceptionDetails"].get("text", ""))
            if msg.get("id") == mid:
                return msg.get("result", msg)

    def evaluate(expr):
        r = cdp("Runtime.evaluate", {"expression": expr, "returnByValue": True, "awaitPromise": True})
        if "exceptionDetails" in r:
            return {"_error": r["exceptionDetails"].get("text", "eval error")}
        return r.get("result", {}).get("value")

    def nav(hash_path, wait=2.5):
        js_errors.clear()
        evaluate("window.location.hash = '%s'" % hash_path)
        time.sleep(wait)

    cdp("Runtime.enable"); cdp("Page.enable")
    cdp("Page.navigate", {"url": FRONTEND}); time.sleep(2)
    evaluate("localStorage.setItem('erp_auth_token', '%s')" % TOKEN)
    cdp("Page.reload"); time.sleep(3)

    def record(label, ok, detail=""):
        results.append((label, ok and not js_errors, detail, list(js_errors)))

    # 1. 生产销售产品页：点击"编辑"应弹出 Modal（验证 trigger 修复）
    nav("#/production-sales-products")
    clicked = evaluate("""(() => {
      const btns = [...document.querySelectorAll('button')].filter(b => b.innerText.replace(/\\s/g,'') === '编辑');
      if (!btns.length) return 'no-edit-button';
      btns[0].click();
      return 'clicked';
    })()""")
    time.sleep(1)
    modal = evaluate("document.body.innerText.includes('编辑产品 ·')") or False
    record("销售产品编辑按钮弹窗", clicked == 'clicked' and modal,
           "clicked=%s modal=%s" % (clicked, modal))
    # 关闭弹窗
    evaluate("""(() => { const bs=[...document.querySelectorAll('button')].filter(b=>b.innerText.trim()==='取消'); if(bs.length) bs[bs.length-1].click(); })()""")
    time.sleep(0.5)

    # 2. 原料品页：新建弹窗不应有关联产线，分类应含"原料"
    nav("#/production-material-products")
    # 先确认标题与列表
    body = evaluate("document.body.innerText") or ""
    title_ok = "原料品（原料 / 辅料 / 包材）" in body
    # 找"新建产品"按钮点击
    clicked2 = evaluate("""(() => {
      const bs=[...document.querySelectorAll('button')].filter(b=>b.innerText.includes('新建'));
      if(!bs.length) return 'no-new-button'; bs[0].click(); return 'clicked';
    })()""")
    time.sleep(1)
    body2 = evaluate("document.body.innerText") or ""
    no_pipeline = "关联产线及日产量" not in body2
    has_material_cat = "原料" in body2
    record("原料品新建无产线+含原料分类",
           title_ok and clicked2 == 'clicked' and no_pipeline and has_material_cat,
           "title=%s clicked=%s noPipeline=%s hasCat=%s" % (title_ok, clicked2, no_pipeline, has_material_cat))
    evaluate("""(() => { const bs=[...document.querySelectorAll('button')].filter(b=>b.innerText.trim()==='取消'); if(bs.length) bs[bs.length-1].click(); })()""")
    time.sleep(0.5)

    # 3. 分页：点击第2页，页码应变为2（验证翻页修复）
    nav("#/sales-products")
    rows_before = evaluate("""(() => {
      const el=[...document.querySelectorAll('.ant-pagination-item')].map(x=>x.innerText.trim());
      return el.join(',');
    })()""")
    p2 = evaluate("""(() => {
      const el=[...document.querySelectorAll('.ant-pagination-item-2')];
      if(!el.length) return 'no-page2'; el[0].click(); return 'clicked';
    })()""")
    time.sleep(1.5)
    current = evaluate("""(() => {
      const el=document.querySelector('.ant-pagination-item-active');
      return el ? el.innerText.trim() : 'none';
    })()""")
    record("翻页生效", p2 == 'clicked' and current == '2',
           "pages=%s click=%s current=%s" % (rows_before, p2, current))

    # 4. 排产确认弹窗：产线/开始日期/结束日期
    # 排产按钮在行展开区（rowButtons），先点击第一行的展开图标
    nav("#/production-workorders", 3.5)
    evaluate("""(() => {
      const ex=document.querySelector('.ant-table-row-expand-icon-cell .ant-table-row-expand-icon');
      if(ex) ex.click();
    })()""")
    time.sleep(1)
    clicked3 = evaluate("""(() => {
      const bs=[...document.querySelectorAll('button')].filter(b=>b.innerText.replace(/\\s/g,'')==='排产');
      if(!bs.length) return 'no-schedule-button'; bs[0].click(); return 'clicked';
    })()""")
    time.sleep(2)
    body3 = evaluate("document.body.innerText") or ""
    has_line = "排产产线" in body3
    has_start = "开始日期" in body3
    has_end = "结束日期" in body3
    record("排产确认页产线+日期",
           clicked3 == 'clicked' and has_line and has_start and has_end,
           "clicked=%s line=%s start=%s end=%s" % (clicked3, has_line, has_start, has_end))

    # 5. AI 助理日志面板（配置显示真实模型）
    nav("#/copilot")
    body4 = evaluate("document.body.innerText") or ""
    ai_ok = "当前模型：ark/deepseek-v4-1-flash-economy-261017" in body4
    record("AI助理显示真实模型", ai_ok, "found=%s" % ai_ok)

    try:
        shot = cdp("Page.captureScreenshot", {"format": "png"})
        if shot.get("data"):
            with open(SHOT, "wb") as f:
                f.write(base64.b64decode(shot["data"]))
    except Exception:
        pass

    print("=== v4.3 前端验证 ===")
    passed = 0
    for label, ok, detail, errs in results:
        if ok:
            print("PASS", label, "|", detail); passed += 1
        else:
            print("FAIL", label, "|", detail, "| JS错误:", errs)
    print("==== 结果：PASS=%d FAIL=%d ====" % (passed, len(results) - passed))
    ws.close()
finally:
    if proc:
        proc.terminate()
