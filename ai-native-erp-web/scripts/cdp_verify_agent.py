# -*- coding: utf-8 -*-
"""CDP 验证 AI 助理页（v4）：会话列表、模型配置、历史记录区域渲染，无 JS 错误。"""
import base64
import json
import os
import subprocess
import sys
import time
import urllib.request

import websocket

EDGE = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"
PROFILE = os.path.join(os.environ.get("TEMP", "/tmp"), "erp_cdp_agent")
PORT = 9337
FRONTEND = "http://127.0.0.1:5173/"
TOKEN = sys.argv[1]
SHOT = os.path.join(os.environ.get("TEMP", "/tmp"), "agent_chat_verify.png")

proc = subprocess.Popen([EDGE, "--headless=new", "--disable-gpu", "--no-sandbox",
    "--remote-debugging-port=%d" % PORT, "--user-data-dir=" + PROFILE,
    "--window-size=1600,1000", "about:blank"],
    stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
try:
    pages = []
    for _ in range(40):
        try:
            with urllib.request.urlopen("http://127.0.0.1:%d/json" % PORT, timeout=2) as r:
                pages = json.loads(r.read().decode())
                if pages: break
        except Exception: time.sleep(0.5)
    pages = [p for p in pages if p.get("type") == "page" and "webSocketDebuggerUrl" in p]
    ws = websocket.create_connection(pages[0]["webSocketDebuggerUrl"], timeout=30)
    seq = [0]; events = []
    def cdp(m, p=None, t=30):
        seq[0] += 1; mid = seq[0]
        ws.send(json.dumps({"id": mid, "method": m, "params": p or {}})); ws.settimeout(t)
        while True:
            msg = json.loads(ws.recv())
            if msg.get("method") in ("Runtime.exceptionThrown", "Log.entryAdded"):
                events.append(msg)
            if msg.get("id") == mid: return msg.get("result", msg)
    def ev(e):
        r = cdp("Runtime.evaluate", {"expression": e, "returnByValue": True, "awaitPromise": True})
        return r.get("result", {}).get("value") if "result" in r else r
    cdp("Runtime.enable"); cdp("Log.enable"); cdp("Page.enable")

    cdp("Page.navigate", {"url": FRONTEND}); time.sleep(3)
    ev("localStorage.setItem('erp_auth_token', %s)" % json.dumps(TOKEN))
    cdp("Page.reload", {"ignoreCache": True}); time.sleep(5)
    # 等待权限加载
    for _ in range(10):
        body = ev("(document.body.innerText||'')")
        if isinstance(body, str) and ('退出' in body or 'AI 助理' in body or '总览' in body): break
        time.sleep(1)
    ev("window.location.hash = '#/copilot'"); time.sleep(4)

    result = ev("""(() => {
      const t = document.body.innerText || '';
      return {
        hash: location.hash,
        hasTitle: t.includes('AI 助理') || t.includes('历史会话'),
        hasHistoryPanel: t.includes('历史会话'),
        hasModelPanel: t.includes('模型配置'),
        hasToolEntry: t.includes('工具目录'),
        hasSender: !!document.querySelector('.ant-sender') || t.includes('输入指令'),
        hasWelcome: t.includes('我是 AI 助理'),
        hasOldFields: t.includes('系统提示词') || t.includes('最大 Token') || t.includes('温度'),
        sample: t.slice(0, 500)
      };
    })()""")
    print("=== DOM ===")
    print(json.dumps(result, ensure_ascii=False, indent=2))

    errs = []
    for e in events:
        if e.get("method") == "Runtime.exceptionThrown":
            errs.append("EXC:" + e["params"].get("exceptionDetails", {}).get("text", ""))
        elif e.get("method") == "Log.entryAdded":
            en = e["params"].get("entry", {})
            if en.get("level") == "error" and "404" not in en.get("text", ""):
                errs.append("LOG:" + en.get("text", "")[:150])
    print("JS_ERRORS=", json.dumps(errs[:10], ensure_ascii=False))

    shot = cdp("Page.captureScreenshot", {"format": "png"}, t=60)
    if "data" in shot:
        with open(SHOT, "wb") as f: f.write(base64.b64decode(shot["data"]))
        print("SCREENSHOT=" + SHOT)

    ok = (result.get("hasHistoryPanel") and result.get("hasModelPanel")
          and result.get("hasToolEntry") and not result.get("hasOldFields")
          and not errs)
    print("VERIFY_RESULT=" + ("PASS" if ok else "FAIL"))
    ws.close()
finally:
    proc.terminate()
    try: proc.wait(timeout=5)
    except Exception: proc.kill()
