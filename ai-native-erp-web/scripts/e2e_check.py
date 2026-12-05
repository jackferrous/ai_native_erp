# -*- coding: utf-8 -*-
"""前后端分离端到端验证：通过 Vite 代理访问 v1 接口 + SSE。
契约：成功响应 {"code":"0","message":"ok","request_id":...,"data":...}。
"""
import json
import sys
import urllib.request

BASE = "http://127.0.0.1:5173/api/v1"
PASS = []
FAIL = []


def call(path, method="GET", body=None):
    data = json.dumps(body, ensure_ascii=False).encode("utf-8") if body is not None else None
    req = urllib.request.Request(BASE + path, data=data, method=method,
                                 headers={"Content-Type": "application/json; charset=utf-8"})
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            raw = r.read().decode("utf-8")
            return json.loads(raw), raw
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8")
        try:
            return json.loads(raw), raw
        except Exception:
            return {}, raw
    except Exception as e:
        return {"_exception": str(e)}, str(e)


def check(name, path, method="GET", body=None, verify=None):
    obj, raw = call(path, method, body)
    ok = obj.get("code") == "0"
    detail = ""
    if ok and verify:
        ok, detail = verify(obj)
    (PASS if ok else FAIL).append(name)
    print(("PASS " if ok else "FAIL ") + name + (" | " + detail if detail else ""))
    if not ok:
        print("     RAW: " + raw[:300])


# ===== 测试隔离：e2e 依赖 mock 模型产生确定性 SSE 事件与门控行为 =====
# 匿名访问走 SYSTEM 用户；先快照其生效配置并切到 mock，末尾精确恢复，避免污染。
_snapshot = call("GET", "/agent/models/active")[0].get("data")
call("POST", "/agent/models", {
    "name": "e2e-mock", "provider": "mock", "model": "mock-agent",
    "base_url": "", "api_key": ""
})


def page_check(obj):
    data = obj.get("data")
    ok = isinstance(data, dict) and isinstance(data.get("items"), list) and isinstance(obj.get("meta"), dict)
    return ok, "items=%d total=%s" % (len(data.get("items", [])) if isinstance(data, dict) else -1,
                                      obj.get("meta", {}).get("total"))


def list_check(obj):
    data = obj.get("data")
    return isinstance(data, list), "rows=%d" % (len(data) if isinstance(data, list) else -1)


check("health", "/health", verify=lambda o: (o.get("data", {}).get("status") == "healthy",
                                             o.get("data", {}).get("api_version", "")))
check("modules", "/modules", verify=lambda o: (isinstance(o.get("data"), list) and len(o["data"]) >= 8,
                                               "modules=%d" % len(o.get("data", []))))
check("state", "/state", verify=lambda o: (isinstance(o.get("data"), dict), "state keys=%d" % len(o.get("data", {}))))

for name, path in [
    ("customers", "/customers"), ("products", "/products"), ("sales/orders", "/sales/orders"),
    ("inventory/stock", "/inventory/stock"), ("inventory/movements", "/inventory/movements"),
    ("production/work-orders", "/production/work-orders"), ("procurement/purchase-orders", "/procurement/purchase-orders"),
    ("finance/receivables", "/finance/receivables"), ("finance/payables", "/finance/payables"),
    ("hr/employees", "/hr/employees"), ("service/tickets", "/service/tickets"),
    ("service/returns", "/service/returns"), ("hardware/devices", "/hardware/devices"),
    ("hardware/events", "/hardware/events"), ("pipelines", "/pipelines"),
    ("pipelines/components", "/pipelines/components"), ("events", "/events"),
    ("events/dead-letters", "/events/dead-letters"), ("sagas", "/sagas"),
    ("analytics/records", "/analytics/records"),
]:
    # 全局改造后所有列表接口统一分页 envelope；仅 pipelines/components 仍是数组
    if path in ("/pipelines/components",):
        check("page " + name, path + "?page=1&page_size=5", verify=list_check)
    else:
        check("page " + name, path + "?page=1&page_size=5", verify=page_check)

check("analytics/trend", "/analytics/trend", verify=list_check)

check("agent/chat sync", "/agent/chat", "POST", {"text": "查询客户C001的库存", "session_id": "e2e-sync"},
      verify=lambda o: (o.get("data", {}).get("intent") is not None, "intent=%s" % o.get("data", {}).get("intent")))

# SSE
data = json.dumps({"text": "查看库存", "session_id": "e2e-stream"}, ensure_ascii=False).encode("utf-8")
req = urllib.request.Request(BASE + "/agent/chat/stream", data=data,
                             headers={"Content-Type": "application/json; charset=utf-8"})
try:
    with urllib.request.urlopen(req, timeout=30) as r:
        events = []
        for line in r:
            text = line.decode("utf-8").strip()
            if text.startswith("event:"):
                events.append(text.split(":", 1)[1].strip())
        ok = all(e in events for e in ("run_start", "intent_parsed", "plan", "tool_start", "tool_end", "done"))
        (PASS if ok else FAIL).append("agent/chat/stream SSE")
        print(("PASS " if ok else "FAIL ") + "agent/chat/stream SSE | events=" + ",".join(events))
except Exception as e:
    FAIL.append("agent/chat/stream SSE")
    print("FAIL agent/chat/stream SSE | " + str(e))

check("agent confirmation gate", "/agent/chat", "POST",
      {"text": "给客户C001下单P001 50件", "session_id": "e2e-gate"},
      verify=lambda o: (o.get("data", {}).get("confirmation_required") is True, "gate ok"))

# 恢复用户原配置（含真实 API Key 由后端按 config_id 自动保留）
if _snapshot and _snapshot.get("config_id"):
    restore = {"config_id": _snapshot["config_id"]}
    for k in ("name", "provider", "model", "base_url", "api_key", "protocol", "web_search"):
        if k in _snapshot:
            restore[k] = _snapshot[k]
    call("POST", "/agent/models", restore)

print("\n==== %d/%d PASS ====" % (len(PASS), len(PASS) + len(FAIL)))
if FAIL:
    print("FAILED: " + ", ".join(FAIL))
    sys.exit(1)
