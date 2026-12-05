# -*- coding: utf-8 -*-
"""CDP 无头浏览器验证 v4.1 新增页面：库存台账(WMS) 与 硬件接入 渲染无报错。"""
import json
import os
import subprocess
import sys
import time
import urllib.request

import websocket

EDGE = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"
PROFILE = os.path.join(os.environ.get("TEMP", "/tmp"), "erp_cdp_profile_v41")
DEBUG_PORT = 9341
FRONTEND = "http://127.0.0.1:5173/"
TOKEN = open("/tmp/erp_token.txt").read().strip() if os.path.exists("/tmp/erp_token.txt") else (sys.argv[1] if len(sys.argv) > 1 else "")
SHOT = os.path.join(os.environ.get("TEMP", "/tmp"), "v41_verify.png")

proc = None
results = []
try:
    cmd = [EDGE, "--headless=new", "--disable-gpu", "--no-sandbox",
           "--remote-debugging-port=%d" % DEBUG_PORT,
           "--user-data-dir=" + PROFILE, "--window-size=1600,1000", "about:blank"]
    proc = subprocess.Popen(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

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
        print("FAIL 无法连接 Edge 调试端口"); sys.exit(1)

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
                txt = msg["params"]["exceptionDetails"].get("text", "")
                js_errors.append(txt)
            if msg.get("id") == mid:
                return msg.get("result", msg)

    def evaluate(expr):
        r = cdp("Runtime.evaluate", {"expression": expr, "returnByValue": True, "awaitPromise": True})
        if "exceptionDetails" in r:
            return {"_error": r["exceptionDetails"].get("text", "eval error")}
        return r.get("result", {}).get("value")

    cdp("Runtime.enable")
    cdp("Page.enable")

    # 注入 token 并 reload
    cdp("Page.navigate", {"url": FRONTEND})
    time.sleep(2)
    evaluate("localStorage.setItem('erp_auth_token', '%s')" % TOKEN)
    cdp("Page.reload")
    time.sleep(3)

    def check(hash_path, expect_texts, label):
        js_errors.clear()
        evaluate("window.location.hash = '%s'" % hash_path)
        time.sleep(2.5)
        body = evaluate("document.body.innerText") or ""
        ok = all(t in body for t in expect_texts) and not js_errors
        results.append((label, ok, [t for t in expect_texts if t not in body], list(js_errors)))
        return ok

    # 库存 WMS 页
    check("#/inventory-ledger", ["库存台账", "账面库存合计", "可用库存", "库存明细账", "事务流水", "盘点"], "库存台账(WMS)")
    # 硬件页（Tab 容器 + 文档入口）
    check("#/hardware", ["硬件接入文档", "实时操作", "设备能力目录", "设备台账", "事件流水"], "硬件接入")

    # 截图
    try:
        shot = cdp("Page.captureScreenshot", {"format": "png"})
        if shot.get("data"):
            with open(SHOT, "wb") as f:
                import base64
                f.write(base64.b64decode(shot["data"]))
    except Exception:
        pass

    print("=== v4.1 前端页面验证 ===")
    passed = 0
    for label, ok, missing, errs in results:
        if ok:
            print("PASS", label)
            passed += 1
        else:
            print("FAIL", label, "| 缺失:", missing, "| JS错误:", errs)
    print("==== 结果：PASS=%d FAIL=%d ====" % (passed, len(results) - passed))
    ws.close()
finally:
    if proc:
        proc.terminate()
