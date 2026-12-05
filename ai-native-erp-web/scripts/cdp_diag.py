# -*- coding: utf-8 -*-
import json, os, subprocess, sys, time, urllib.request
import websocket

EDGE = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"
PROFILE = os.path.join(os.environ.get("TEMP", "/tmp"), "erp_cdp_diag")
PORT = 9335
URL = "http://127.0.0.1:5173/#/production-plan"
TOKEN = sys.argv[1]
proc = subprocess.Popen([EDGE, "--headless=new", "--disable-gpu", "--no-sandbox",
    "--remote-debugging-port=%d" % PORT, "--user-data-dir=" + PROFILE,
    "--window-size=1600,1000", "about:blank"],
    stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
try:
    pages = []
    for _ in range(40):
        try:
            with urllib.request.urlopen("http://127.0.0.1:%d/json" % PORT, timeout=2) as r:
                pages = json.loads(r.read().decode());
                if pages: break
        except Exception: time.sleep(0.5)
    ws = websocket.create_connection(pages[0]["webSocketDebuggerUrl"], timeout=30)
    seq=[0]; events=[]
    def cdp(m,p=None,t=30):
        seq[0]+=1; mid=seq[0]
        ws.send(json.dumps({"id":mid,"method":m,"params":p or {}})); ws.settimeout(t)
        while True:
            msg=json.loads(ws.recv())
            if msg.get("method") in ("Runtime.exceptionThrown","Log.entryAdded","Network.loadingFailed"):
                events.append(msg)
            if msg.get("id")==mid: return msg.get("result",msg)
    def ev(e):
        r=cdp("Runtime.evaluate",{"expression":e,"returnByValue":True,"awaitPromise":True})
        return r.get("result",{}).get("value") if "result" in r else r
    cdp("Runtime.enable"); cdp("Log.enable"); cdp("Network.enable"); cdp("Page.enable")
    # 先访问域设置 token
    cdp("Page.navigate",{"url":"http://127.0.0.1:5173/"}); time.sleep(3)
    ev("localStorage.setItem('erp_auth_token', %s)" % json.dumps(TOKEN))
    # 用 JS 跳转
    ev("window.location.href = %s" % json.dumps(URL))
    time.sleep(6)
    diag = ev("""(() => ({
      readyState: document.readyState,
      href: location.href,
      hash: location.hash,
      title: document.title,
      rootLen: (document.getElementById('root')||{}).innerHTML?.length || 0,
      bodyLen: (document.body.innerText||'').length,
      bodySample: (document.body.innerText||'').slice(0,300),
      token: localStorage.getItem('erp_auth_token')
    }))()""")
    print("DIAG=", json.dumps(diag, ensure_ascii=False))
    errs=[]
    for e in events:
        if e.get("method")=="Runtime.exceptionThrown":
            errs.append("EXC:" + e["params"].get("exceptionDetails",{}).get("text",""))
        elif e.get("method")=="Log.entryAdded":
            en=e["params"].get("entry",{})
            if en.get("level")=="error": errs.append("LOG:" + en.get("text","")[:200])
        elif e.get("method")=="Network.loadingFailed":
            errs.append("NET:" + str(e["params"].get("errorText","")))
    print("ERRORS=", json.dumps(errs[:15], ensure_ascii=False))
    ws.close()
finally:
    proc.terminate()
    try: proc.wait(timeout=5)
    except: proc.kill()
