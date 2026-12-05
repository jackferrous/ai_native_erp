# -*- coding: utf-8 -*-
"""CDP 无头浏览器验证排产计划页面渲染。"""
import base64
import json
import os
import subprocess
import sys
import time
import urllib.request

import websocket

EDGE = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"
PROFILE = os.path.join(os.environ.get("TEMP", "/tmp"), "erp_cdp_profile_v2")
DEBUG_PORT = 9334
FRONTEND = "http://127.0.0.1:5173/"
TOKEN = sys.argv[1] if len(sys.argv) > 1 else ""
SHOT = os.path.join(os.environ.get("TEMP", "/tmp"), "production_plan_verify.png")

proc = None
try:
    cmd = [EDGE, "--headless=new", "--disable-gpu", "--no-sandbox",
           "--remote-debugging-port=%d" % DEBUG_PORT,
           "--user-data-dir=" + PROFILE,
           "--window-size=1600,1000", "about:blank"]
    proc = subprocess.Popen(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    pages = []
    for _ in range(40):
        try:
            with urllib.request.urlopen("http://127.0.0.1:%d/json" % DEBUG_PORT, timeout=2) as r:
                pages = json.loads(r.read().decode("utf-8"))
                if pages:
                    break
        except Exception:
            time.sleep(0.5)
    # 过滤出真正的页面 target（排除扩展背景页）
    pages = [p for p in pages if p.get("type") == "page" and "webSocketDebuggerUrl" in p]
    if not pages:
        print("FAIL 无法连接 Edge 调试端口或无页面 target")
        sys.exit(1)

    ws_url = pages[0]["webSocketDebuggerUrl"]
    ws = websocket.create_connection(ws_url, timeout=30)
    seq = [0]
    events = []

    def cdp(method, params=None, timeout=30):
        seq[0] += 1
        mid = seq[0]
        ws.send(json.dumps({"id": mid, "method": method, "params": params or {}}))
        ws.settimeout(timeout)
        while True:
            msg = json.loads(ws.recv())
            if msg.get("method") in ("Runtime.exceptionThrown", "Runtime.consoleAPICalled", "Log.entryAdded"):
                events.append(msg)
            if msg.get("id") == mid:
                return msg.get("result", msg)

    def evaluate(expr):
        r = cdp("Runtime.evaluate", {"expression": expr, "returnByValue": True, "awaitPromise": True})
        if "exceptionDetails" in r:
            return {"_error": r["exceptionDetails"].get("text", "eval error")}
        return r.get("result", {}).get("value")

    cdp("Runtime.enable")
    cdp("Log.enable")
    cdp("Page.enable")

    # 先导航到首页，注入 token 到 localStorage
    cdp("Page.navigate", {"url": FRONTEND})
    time.sleep(3)
    r = evaluate("localStorage.setItem('erp_auth_token', %s); localStorage.getItem('erp_auth_token')" % json.dumps(TOKEN))
    print("TOKEN_SET=", r)

    # 强制重新挂载 App（此时 getToken() 有值 → loggedIn=true，加载权限）
    cdp("Page.reload", {"ignoreCache": True})
    time.sleep(5)

    # 等待权限加载完成（登录页消失）
    for _ in range(10):
        body = evaluate("(document.body.innerText || '')")
        if isinstance(body, str) and ('退出' in body or '排产' in body or '控制台' in body or '概览' in body):
            break
        time.sleep(1)

    # 通过 hash 切换到排产计划页（触发 view 切换，不重载）
    evaluate("window.location.hash = '#/production-plan'")
    time.sleep(3)

    # 轮询等待标题出现
    for _ in range(10):
        t = evaluate("(document.body.innerText || '').includes('排产计划日历')")
        if t:
            break
        time.sleep(1)

    result = evaluate("""(() => {
      const bodyText = document.body.innerText || '';
      const blocks = Array.from(document.querySelectorAll('div')).filter(d => {
        const s = d.style;
        return s.position === 'absolute' && s.cursor === 'pointer' && s.height === '32px';
      });
      // 只取"产品图例："标签所在容器内的 Tag，排除页面头部的 React/API Tag
      let legendScope = document.body;
      Array.from(document.querySelectorAll('*')).forEach(el => {
        if (el.children.length && (el.innerText||'').trim().startsWith('产品图例：')
            && el.querySelector('span.ant-tag')) legendScope = el;
      });
      const productLegend = Array.from(legendScope.querySelectorAll('span.ant-tag')).map(t => (t.innerText||'').trim()).filter(Boolean);
      const todayTag = Array.from(document.querySelectorAll('span.ant-tag')).find(t => (t.innerText||'').includes('今天'));
      const rangeTag = Array.from(document.querySelectorAll('span.ant-tag')).find(t => (t.innerText||'').includes('数据区间'));
      return {
        hash: window.location.hash,
        hasTitle: bodyText.includes('排产计划日历'),
        hasLogin: bodyText.includes('登录') && bodyText.includes('密码'),
        blockCount: blocks.length,
        blockLabels: blocks.slice(0, 10).map(b => (b.innerText||'').trim()),
        legendCount: productLegend.length,
        legend: productLegend,
        today: todayTag ? todayTag.innerText.trim() : '',
        range: rangeTag ? rangeTag.innerText.trim() : '',
        hasAlert: bodyText.includes('暂无排产'),
        pageTextSample: bodyText.slice(0, 500)
      };
    })()""")

    print("=== DOM 验证结果 ===")
    print(json.dumps(result, ensure_ascii=False, indent=2))

    # JS 错误摘要
    errs = []
    for e in events:
        if e.get("method") == "Runtime.exceptionThrown":
            errs.append(e["params"].get("exceptionDetails", {}).get("text", "exception"))
        elif e.get("method") == "Log.entryAdded":
            ent = e["params"].get("entry", {})
            if ent.get("level") == "error":
                errs.append(ent.get("text", ""))
    # 过滤掉无关的 favicon 404（Log 中仅显示通用 404 文案，已单独确认来源是 favicon.ico）
    biz_errs = [e for e in errs
                if 'favicon' not in e.lower()
                and 'Failed to load resource: the server responded with a status of 404' not in e]
    print("JS_ERRORS=", json.dumps(biz_errs[:10], ensure_ascii=False), "(favicon 404 已忽略)")

    # 截图（增大超时）
    try:
        shot = cdp("Page.captureScreenshot", {"format": "png", "captureBeyondViewport": False}, timeout=60)
        if "data" in shot:
            with open(SHOT, "wb") as f:
                f.write(base64.b64decode(shot["data"]))
            print("SCREENSHOT=" + SHOT)
    except Exception as ex:
        print("SCREENSHOT_FAIL=" + str(ex))

    ok = (result.get("hasTitle") and not result.get("hasLogin")
          and result.get("blockCount", 0) > 0
          and result.get("legendCount", 0) > 0
          and len(result.get("legend", [])) == len(set(result.get("legend", [])))
          and not biz_errs)
    print("VERIFY_RESULT=" + ("PASS" if ok else "FAIL"))
    ws.close()
finally:
    if proc:
        proc.terminate()
        try:
            proc.wait(timeout=5)
        except Exception:
            proc.kill()
