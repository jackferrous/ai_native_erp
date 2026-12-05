# -*- coding: utf-8 -*-
"""v4.5 验证：角色化助理类型选择器、工单产品名称/产线名称列、流水线采集设备/当前任务列。"""
import json
import os
import subprocess
import sys
import time
import urllib.request

import websocket

EDGE = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"
PROFILE = os.path.join(os.environ.get("TEMP", "/tmp"), "erp_cdp_profile_v45")
DEBUG_PORT = 9349
FRONTEND = "http://127.0.0.1:5173/"
TOKEN = open("/tmp/erp_token.txt").read().strip() if os.path.exists("/tmp/erp_token.txt") else (sys.argv[1] if len(sys.argv) > 1 else "")
SHOT = os.path.join(os.environ.get("TEMP", "/tmp"), "v45_verify.png")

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
                if pages:
                    break
        except Exception:
            time.sleep(0.5)
    pages = [p for p in pages if p.get("type") == "page" and "webSocketDebuggerUrl" in p]
    if not pages:
        print("FAIL 无法连接 Edge")
        sys.exit(1)
    ws = websocket.create_connection(pages[0]["webSocketDebuggerUrl"], timeout=30)
    seq = [0]
    js_errors = []

    def cdp(method, params=None, timeout=30):
        seq[0] += 1
        mid = seq[0]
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

    cdp("Runtime.enable")
    cdp("Page.enable")
    cdp("Page.navigate", {"url": FRONTEND})
    time.sleep(2)
    evaluate("localStorage.setItem('erp_auth_token', '%s')" % TOKEN)
    cdp("Page.reload")
    time.sleep(3)

    def record(label, ok, detail=""):
        results.append((label, ok and not js_errors, detail, list(js_errors)))

    # 1. AI 助理页：角色化助理类型选择器存在，6 个选项
    nav("#/copilot")
    body = evaluate("document.body.innerText") or ""
    has_assistant_card = "助理类型" in body
    selects = evaluate("document.querySelectorAll('.ant-select').length") or 0
    record("AI助理页含助理类型卡片", has_assistant_card and selects >= 1,
           "card=%s selects=%s" % (has_assistant_card, selects))

    # 2. 助理类型下拉：应含 6 个角色
    nav("#/copilot", 3)
    expanded = evaluate("""(() => {
      const cards=[...document.querySelectorAll('.ant-card')].find(c=>c.innerText.includes('助理类型'));
      if(!cards) return 'no-card';
      const sel=cards.querySelector('.ant-select-selector');
      if(!sel) return 'no-select'; sel.dispatchEvent(new MouseEvent('mousedown',{bubbles:true})); return 'clicked';
    })()""")
    time.sleep(1.5)
    opts = evaluate("""(() => [...document.querySelectorAll('.ant-select-item-option-content,.ant-select-item-option,[role=option]')].map(e=>e.innerText).join('|'))()""") or ""
    role_count = sum(1 for r in ["通用助理", "销售经理助手", "生产经理助手", "库存经理助手", "采购经理助手", "财务经理助手"] if r in opts)
    record("助理类型含6角色", role_count == 6, "expanded=%s roles=%s opts=%s" % (expanded, role_count, opts[:120]))
    evaluate("document.body.click()")

    # 3. 生产工单页：表头含产品名称、产线名称、排产时间
    nav("#/production-workorders")
    body = evaluate("document.body.innerText") or ""
    wo_headers = all(h in body for h in ["产品名称", "产线名称", "排产时间"])
    record("工单表头中文+名称列", wo_headers, "headers=%s" % wo_headers)

    # 4. 流水线页：表头含采集设备、当前生产任务
    nav("#/pipeline")
    body = evaluate("document.body.innerText") or ""
    pipe_headers = all(h in body for h in ["采集设备", "当前生产任务", "今日产量"])
    record("流水线采集设备/当前任务列", pipe_headers, "headers=%s" % pipe_headers)

    # 5. 新建工单弹窗：含快捷填入与中文转译提示
    nav("#/production-workorders")
    created = evaluate("""(() => {
      const bs=[...document.querySelectorAll('button')].filter(b=>b.innerText.replace(/\\s/g,'')==='新建工单');
      if(!bs.length) return 'no-btn'; bs[0].click(); return 'clicked';
    })()""")
    time.sleep(1)
    body = evaluate("document.body.innerText") or ""
    has_quick = "填入 1000" in body or "填入1000" in body.replace(" ", "")
    has_zh = "中文转译" in body
    record("新建工单快捷填入+中文转译", created == 'clicked' and has_quick and has_zh,
           "created=%s quick=%s zh=%s" % (created, has_quick, has_zh))

    try:
        cdp("Page.captureScreenshot", {"format": "png"})
    except Exception:
        pass

finally:
    if proc:
        proc.terminate()

passed = sum(1 for r in results if r[1])
total = len(results)
for label, ok, detail, errs in results:
    print(("PASS " if ok else "FAIL ") + label + ((" | " + detail) if detail else ""))
    for e in errs[:2]:
        print("   JS:", e[:160])
print("\n==== v4.5 验证：PASS=%d FAIL=%d ====" % (passed, total - passed))
sys.exit(0 if passed == total else 1)
