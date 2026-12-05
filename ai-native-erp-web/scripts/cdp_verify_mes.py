# -*- coding: utf-8 -*-
"""v4.6 前端验证：MES 菜单分组、加工单看板、项目管理、产线大屏、预警中心、用户管理。"""
import json
import os
import subprocess
import sys
import time
import urllib.request

import websocket

EDGE = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"
PROFILE = os.path.join(os.environ.get("TEMP", "/tmp"), "erp_cdp_profile_v46")
DEBUG_PORT = 9350
FRONTEND = "http://127.0.0.1:5173/"
TOKEN = open("/tmp/erp_token.txt").read().strip() if os.path.exists("/tmp/erp_token.txt") else (sys.argv[1] if len(sys.argv) > 1 else "")
SHOT = os.path.join(os.environ.get("TEMP", "/tmp"), "v46_mes_verify.png")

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

    def record(label, ok, detail=""):
        results.append((label, ok and not js_errors, detail, list(js_errors)))

    cdp("Runtime.enable")
    cdp("Page.enable")
    cdp("Page.navigate", {"url": FRONTEND})
    time.sleep(2)
    evaluate("localStorage.setItem('erp_auth_token', '%s')" % TOKEN)
    cdp("Page.reload")
    time.sleep(3)

    # 1. 菜单：生产执行 (MES) 分组与截图中的核心菜单（先展开“生产管理”二级菜单）
    nav("#/overview", 2)
    expanded = evaluate("""(() => {
      const nodes=[...document.querySelectorAll('.ant-menu-submenu-title')];
      const n=nodes.find(e=>e.innerText.includes('生产管理'));
      if(!n) return 'no-submenu'; n.click(); return 'clicked';
    })()""")
    time.sleep(1)
    body = evaluate("document.body.innerText") or ""
    menu_labels = ["生产执行 (MES)", "项目管理", "工作日报", "产线大屏", "预警中心",
                   "数据生产", "生产管理", "加工单看板", "生产任务", "报工记录",
                   "工艺路线", "工序管理", "外协加工", "成本分摊", "机台管理",
                   "岗位安排", "不良品", "工序附件", "用户管理"]
    missing_menu = [m for m in menu_labels if m not in body]
    record("MES 菜单齐全", not missing_menu, "expanded=%s missing=%s" % (expanded, missing_menu))

    # 2. 加工单看板：视图标签 + 筛选 + 汇总 + 表格列
    nav("#/mes-workorders", 3)
    body = evaluate("document.body.innerText") or ""
    board_items = ["全部视图", "七天内到期单", "急单", "本月订单", "A区设备订单", "B区设备报价",
                   "待生产", "研发", "工单状态", "是否逾期", "优先级", "合计计划数",
                   "实际生产数", "逾期单数", "加工单号", "商品编号", "商品图片",
                   "工序进度详情", "交货日期", "批量操作", "展开子级", "列配置", "移动端卡片配置"]
    missing_board = [x for x in board_items if x not in body]
    record("加工单看板元素", not missing_board, "missing=%s" % missing_board)
    headers = evaluate("""(() => [...document.querySelectorAll('.ant-table-thead th')].map(e=>e.innerText.trim()).filter(Boolean).join('|'))()""") or ""
    record("看板表头中文", all(h in headers for h in ["加工单号", "优先级", "状态", "商品", "计划数", "实际生产数", "工序进度详情", "交货日期"]),
           headers[:180])

    # 3. 项目管理：工具栏与中文字段
    nav("#/mes-projects")
    body = evaluate("document.body.innerText") or ""
    record("项目管理页", all(x in body for x in ["项目管理", "项目编号", "负责人", "开始日期", "结束日期"]),
           "title=%s" % ("项目管理" in body))

    # 4. 产线大屏：统计卡
    nav("#/mes-line-dashboard")
    body = evaluate("document.body.innerText") or ""
    record("产线大屏页", all(x in body for x in ["产线大屏", "产线数量", "正在生产", "今日产量", "当前生产任务"]),
           "stats=%s" % all(x in body for x in ["产线数量", "正在生产", "今日产量"]))

    # 5. 预警中心：扫描按钮 + 列表
    nav("#/mes-alerts")
    body = evaluate("document.body.innerText") or ""
    record("预警中心页", all(x in body for x in ["预警中心", "扫描预警", "预警总数", "未处理", "预警记录"]),
           "scan=%s" % ("扫描预警" in body))

    # 6. 用户管理入口：依次切换到「用户管理」「权限码目录」标签
    nav("#/user-admin")
    body = evaluate("document.body.innerText") or ""
    has_entry = "用户管理" in body
    clicked = evaluate("""(() => {
      const tabs=[...document.querySelectorAll('.ant-tabs-tab')];
      const t=tabs.find(e=>e.innerText.includes('用户管理'));
      if(!t) return 'no-tab'; t.click(); return 'clicked';
    })()""")
    time.sleep(1)
    body = evaluate("document.body.innerText") or ""
    has_users = "用户列表" in body
    clicked2 = evaluate("""(() => {
      const tabs=[...document.querySelectorAll('.ant-tabs-tab')];
      const t=tabs.find(e=>e.innerText.includes('权限码目录'));
      if(!t) return 'no-tab'; t.click(); return 'clicked';
    })()""")
    time.sleep(1)
    body = evaluate("document.body.innerText") or ""
    has_catalog = "mes:project:list" in body
    record("用户管理页", has_entry and has_users and has_catalog,
           "entry=%s users=%s catalog=%s clicks=%s/%s" % (has_entry, has_users, has_catalog, clicked, clicked2))

    # 7. 截图保存（便于人工复核）
    nav("#/mes-workorders", 2)
    try:
        shot = cdp("Page.captureScreenshot", {"format": "png"})
        if shot.get("data"):
            import base64
            with open(SHOT, "wb") as f:
                f.write(base64.b64decode(shot["data"]))
    except Exception:
        pass

finally:
    if proc:
        proc.terminate()

print("")
for label, ok, detail, errs in results:
    print(("PASS " if ok else "FAIL ") + label + (" | " + detail if detail else ""))
    if errs and not ok:
        print("     JS: " + "; ".join(errs[:3]))
passed = sum(1 for _, ok, _, _ in results if ok)
print("\nMES 前端验证：%d PASS / %d FAIL" % (passed, len(results) - passed))
if passed != len(results):
    raise SystemExit(1)
