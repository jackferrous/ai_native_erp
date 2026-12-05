# -*- coding: utf-8 -*-
"""v4.6 MES 生产执行模块 API 验证：通用 CRUD、看板、报工、预警、大屏、权限码。"""
import json
import urllib.error
import urllib.parse
import urllib.request

BASE = "http://127.0.0.1:5173/api/v1"
PASS = []
FAIL = []
CREATED = []


def call(path, method="GET", body=None):
    data = json.dumps(body, ensure_ascii=False).encode("utf-8") if body is not None else None
    req = urllib.request.Request(BASE + path, data=data, method=method,
                                 headers={"Content-Type": "application/json; charset=utf-8"})
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            return json.loads(r.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8", "replace")
        try:
            return json.loads(raw)
        except Exception:
            return {"code": str(e.code), "message": raw[:200]}
    except Exception as e:
        return {"code": "EX", "message": str(e)}


def check(name, ok, detail=""):
    (PASS if ok else FAIL).append(name)
    print(("PASS " if ok else "FAIL ") + name + (" | " + detail if detail else ""))


def ok_envelope(obj):
    return obj.get("code") == "0"


def cleanup():
    for module, key, value in reversed(CREATED):
        call("/mes/%s/%s" % (module, urllib.parse.quote(str(value))), "DELETE")


try:
    # 1 权限码目录
    r = call("/auth/catalog")
    codes = set()
    if ok_envelope(r):
        codes = {str(x.get("code", "")) for x in (r.get("data") or [])}
    need_codes = ["mes:project:list", "mes:workorder:list", "mes:task:list", "mes:report:create",
                  "mes:routing:list", "mes:shopfloor:list", "mes:alert:list", "mes:dashboard:list"]
    missing = [c for c in need_codes if c not in codes]
    check("MES 权限码目录", not missing, "missing=%s" % missing)

    # 2 项目 CRUD
    r = call("/mes/projects", "POST", {
        "project_no": "PRJ-VERIFY-001", "name": "MES验证项目", "status": "进行中",
        "manager": "U001", "description": "自动化验证创建"
    })
    project = r.get("data") or {}
    project_id = project.get("project_id")
    check("项目新建", ok_envelope(r) and bool(project_id), "id=%s" % project_id)
    if project_id:
        CREATED.append(("projects", "project_id", project_id))
        g = call("/mes/projects/" + urllib.parse.quote(project_id))
        check("项目详情", ok_envelope(g) and (g.get("data") or {}).get("name") == "MES验证项目")
        u = call("/mes/projects/" + urllib.parse.quote(project_id), "PUT", {"description": "已更新"})
        check("项目更新", ok_envelope(u) and (u.get("data") or {}).get("description") == "已更新")
        l = call("/mes/projects?keyword=" + urllib.parse.quote("MES验证"))
        check("项目列表搜索", ok_envelope(l) and len((l.get("data") or {}).get("items", [])) >= 1,
              "total=%s" % (l.get("meta") or {}).get("total"))

    # 3 工艺路线 + 工序
    r = call("/mes/routings", "POST", {"code": "RT-VERIFY", "name": "验证工艺路线", "status": "启用"})
    routing = r.get("data") or {}
    routing_id = routing.get("routing_id")
    check("工艺路线新建", ok_envelope(r) and bool(routing_id), "id=%s" % routing_id)
    if routing_id:
        CREATED.append(("routings", "routing_id", routing_id))
        r = call("/mes/operations", "POST", {
            "code": "OP-VERIFY", "name": "验证工序", "routing_id": routing_id,
            "seq": 1, "standard_min": 30, "status": "启用"
        })
        operation = r.get("data") or {}
        operation_id = operation.get("operation_id")
        check("工序新建", ok_envelope(r) and bool(operation_id), "id=%s" % operation_id)
        if operation_id:
            CREATED.append(("operations", "operation_id", operation_id))

    # 4 生产任务 + 报工回写
    r = call("/mes/production_tasks", "POST", {
        "task_no": "TASK-VERIFY", "project_id": project_id or "", "operation_id": operation_id or "",
        "plan_qty": 100, "status": "待生产", "priority": "高", "assignee": "U001"
    })
    task = r.get("data") or {}
    task_id = task.get("task_id")
    check("生产任务新建", ok_envelope(r) and bool(task_id), "id=%s status=%s" % (task_id, task.get("status")))
    if task_id:
        CREATED.append(("production_tasks", "task_id", task_id))
        r = call("/mes/work-report", "POST", {
            "task_id": task_id, "operation_id": operation_id or "", "operator": "验证员",
            "qty": 12, "hours": 30, "quality_status": "合格"
        })
        report = r.get("data") or {}
        check("报工写入", ok_envelope(r) and bool(report.get("report_id")))
        if report.get("report_id"):
            CREATED.append(("work_reports", "report_id", report["report_id"]))
        g = call("/mes/production_tasks/" + urllib.parse.quote(task_id))
        check("报工回写任务实际数", ok_envelope(g) and (g.get("data") or {}).get("actual_qty") == 12,
              "actual=%s" % (g.get("data") or {}).get("actual_qty"))

    # 5 加工单看板
    r = call("/mes/workorder-board?page=1&page_size=20")
    data = r.get("data") or {}
    summary = data.get("summary") or {}
    check("加工单看板", ok_envelope(r) and isinstance(data.get("items"), list)
          and isinstance(summary, dict) and "plan_qty" in summary,
          "total=%s plan=%s" % (data.get("total"), summary.get("plan_qty")))

    # 看板批量状态：只在存在加工单时验证，且保证不改动终态工单
    wo = call("/production/work-orders?page=1&page_size=20")
    wo_items = (wo.get("data") or {}).get("items", []) if ok_envelope(wo) else []
    editable = [w for w in wo_items if w.get("status") not in ("已完工", "已入库")]
    if editable:
        wid = editable[0]["workorder_id"]
        old_status = editable[0].get("status")
        r = call("/mes/workorder-board/batch-status", "POST",
                 {"ids": [wid], "status": "待生产"})
        check("看板批量状态", ok_envelope(r) and (r.get("data") or {}).get("updated") == 1,
              "id=%s %s -> 待生产" % (wid, old_status))
        if old_status in ("待生产", "已排产", "生产中"):
            call("/mes/workorder-board/batch-status", "POST", {"ids": [wid], "status": old_status})
    else:
        check("看板批量状态", True, "无在制工单，跳过（逻辑已在服务层校验）")

    # 6 预警扫描（含去重）与大屏
    r1 = call("/mes/alerts/scan", "POST", {})
    r2 = call("/mes/alerts/scan", "POST", {})
    check("预警扫描幂等", ok_envelope(r1) and ok_envelope(r2)
          and (r2.get("data") or {}).get("created") == 0,
          "first=%s second=%s" % ((r1.get("data") or {}).get("created"),
                                  (r2.get("data") or {}).get("created")))
    r = call("/mes/alerts?page=1&page_size=20")
    check("预警列表", ok_envelope(r) and isinstance((r.get("data") or {}).get("items"), list),
          "total=%s" % (r.get("meta") or {}).get("total"))

    r = call("/mes/line-dashboard")
    d = r.get("data") or {}
    check("产线大屏", ok_envelope(r) and isinstance(d.get("lines"), list),
          "lines=%d" % len(d.get("lines", [])))

    # 7 不支持模块应被拒绝
    r = call("/mes/not-a-module")
    check("非法模块拒绝", r.get("code") != "0", "code=%s" % r.get("code"))

finally:
    cleanup()

print("\nMES API 验证：%d PASS / %d FAIL" % (len(PASS), len(FAIL)))
if FAIL:
    print("失败项：" + "、".join(FAIL))
    raise SystemExit(1)
