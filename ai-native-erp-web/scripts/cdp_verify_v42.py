# -*- coding: utf-8 -*-
"""CDP 验证 v4.2 页面：销售产品(无新建)、生产销售产品/原料品菜单、AI 助理日志面板。"""
import base64
import json
import os
import subprocess
import sys
import time
import urllib.request

import websocket

EDGE = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"
PROFILE = os.path.join(os.environ.get("TEMP", "/tmp"), "erp_cdp_profile_v42")
DEBUG_PORT = 9342
FRONTEND = "http://127.0.0.1:5173/"
TOKEN = open("/tmp/erp_token.txt").read().strip() if os.path.exists("/tmp/erp_token.txt") else (sys.argv[1] if len(sys.argv) > 1 else "")
SHOT = os.path.join(os.environ.get("TEMP", "/tmp"), "v42_verify.png")

proc = None
results = []
try:
    cmd = [EDGE, "--headless=new", "--disable-gpu", "--no-sandbox",
           "--remote-debugging-port=%d" % DEBUG_PORT, "--user-data-dir=" + PROFILE,
           "--window-size=1600,1000", "about:blank"]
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
        print("FAIL 无法连接 Edge"); sys.exit(1)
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

    cdp("Runtime.enable"); cdp("Page.enable")
    cdp("Page.navigate", {"url": FRONTEND}); time.sleep(2)
    evaluate("localStorage.setItem('erp_auth_token', '%s')" % TOKEN)
    cdp("Page.reload"); time.sleep(3)

    def check(hash_path, expect_present, expect_absent, label, wait=2.5):
        js_errors.clear()
        evaluate("window.location.hash = '%s'" % hash_path)
        time.sleep(wait)
        body = evaluate("document.body.innerText") or ""
        missing = [t for t in expect_present if t not in body]
        unwanted = [t for t in expect_absent if t in body]
        ok = not missing and not unwanted and not js_errors
        results.append((label, ok, missing, unwanted, list(js_errors)))

    # 销售产品页：标题正确、中文列头、不出现"新建产品"按钮或英文 key
    check("#/sales-products", ["产品目录（销售成品 / 半成品）", "阶梯报价", "关联产线", "物料清单"],
          ["新建产品", "pipeline_names", "bom_names", "price_tiers_zh"], "销售产品页(无新建)", 2.5)
    # 生产-销售产品：含编辑、删除操作
    check("#/production-sales-products", ["销售产品（成品 / 半成品）", "删除", "编辑"],
          [], "生产销售产品页(可删)", 2.5)
    # 生产-原料品：分类过滤（标题已更新为生产性质分类）
    check("#/production-material-products", ["原料品（原料 / 辅料 / 包材）", "删除"],
          [], "生产原料品页", 2.5)
    # AI 助理：日志面板相关文案（配置标签）
    check("#/copilot", ["AI 助理", "模型配置", "工具目录"],
          [], "AI助理页", 2.5)

    try:
        shot = cdp("Page.captureScreenshot", {"format": "png"})
        if shot.get("data"):
            with open(SHOT, "wb") as f:
                f.write(base64.b64decode(shot["data"]))
    except Exception:
        pass

    print("=== v4.2 前端验证 ===")
    passed = 0
    for label, ok, missing, unwanted, errs in results:
        if ok:
            print("PASS", label); passed += 1
        else:
            print("FAIL", label, "| 缺失:", missing, "| 不应出现:", unwanted, "| JS错误:", errs)
    print("==== 结果：PASS=%d FAIL=%d ====" % (passed, len(results) - passed))
    ws.close()
finally:
    if proc:
        proc.terminate()
