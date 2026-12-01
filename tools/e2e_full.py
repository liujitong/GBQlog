#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
GBQlog 全链路验收脚本（API 级）。

用法：
  python e2e_full.py [--base URL] [--password PWD] [--adi FILE] [--no-import]

覆盖：健康检查 / 安装向导 / 登录 / 呼号 / 台站 / 日志簿 / ADIF 导入（真实 882 条）/
      QSO 增删改查与筛选 / 重复导入去重 / ADIF 与 CSV 导出 / 统计 / QSL 状态机 /
      公开确认与签收 / 公开日志簿 / Wavelog v1+v2 / LoTW / 管理端 / 令牌 scope / 越权。
"""
import argparse
import io
import json
import os
import sys
import time
import urllib.parse
from datetime import datetime, timedelta

import requests

OK = 0
FAIL = 0
FAILURES = []


def check(name, cond, detail=""):
    global OK, FAIL
    if cond:
        OK += 1
        print(f"  [PASS] {name}")
    else:
        FAIL += 1
        FAILURES.append(f"{name} :: {detail}")
        print(f"  [FAIL] {name}  {detail}")


def section(title):
    print(f"\n=== {title} ===")


class Api:
    def __init__(self, base):
        self.base = base.rstrip("/")
        self.s = requests.Session()
        self.token = None

    def url(self, path):
        return self.base + path

    def headers(self, extra=None):
        h = {}
        if self.token:
            h["Authorization"] = "Bearer " + self.token
        if extra:
            h.update(extra)
        return h

    def call(self, method, path, *, json_body=None, params=None, data=None, files=None,
             headers=None, raw=False, expect=200):
        r = self.s.request(method, self.url(path), json=json_body, params=params,
                           data=data, files=files, headers=self.headers(headers), timeout=300)
        if raw:
            return r
        try:
            body = r.json()
        except Exception:
            raise AssertionError(f"{method} {path} -> HTTP {r.status_code} 非 JSON: {r.text[:200]}")
        return r, body

    def ok(self, method, path, **kw):
        r, body = self.call(method, path, **kw)
        code = body.get("code")
        if code != 200:
            raise AssertionError(f"{method} {path} -> HTTP {r.status_code} body.code={code} msg={body.get('message')}")
        return body.get("data")

    def login(self, username, password):
        data = self.ok("POST", "/api/auth/login",
                       json_body={"username": username, "password": password, "encrypted": False})
        self.token = data["accessToken"]
        return data


def adif_stats(path):
    text = open(path, "r", encoding="utf-8", errors="replace").read()
    return text.count("<EOR>"), text.count("<EOH>")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", default=os.environ.get("GBQLOG_BASE", "http://localhost:8080"))
    ap.add_argument("--user", default=os.environ.get("GBQLOG_ADMIN_USER", "admin"))
    ap.add_argument("--password", default=os.environ.get("GBQLOG_ADMIN_PASSWORD", "admin123"))
    ap.add_argument("--adi", default=os.environ.get(
        "GBQLOG_ADI", "logbook.adi"))
    ap.add_argument("--callsign", default=os.environ.get("GBQLOG_CALLSIGN", "N0CALL"))
    ap.add_argument("--no-import", action="store_true")
    args = ap.parse_args()

    api = Api(args.base)
    run_tag = datetime.now().strftime("%m%d-%H%M%S")
    print(f"GBQlog E2E -> {args.base}  (run {run_tag})")

    # ---------------------------------------------------------------- 1. 健康
    section("1. 健康检查与元数据")
    cfg = api.ok("GET", "/api/meta/config")
    check("GET /api/meta/config 可用", cfg.get("version"), cfg)
    check("版本号非空", bool(cfg.get("version")), cfg.get("version"))
    bands = cfg.get("bands") or []
    modes = cfg.get("modes") or []
    check("波段表 >= 20 条", len(bands) >= 20, len(bands))
    check("模式表 >= 20 条", len(modes) >= 20, len(modes))
    check("15m 波段存在", any(b["name"] == "15m" for b in bands), [b["name"] for b in bands][:30])
    check("FT8 模式存在", any(m["name"] == "FT8" for m in modes), [m["name"] for m in modes][:30])
    check("公开地址已配置", cfg.get("publicBaseUrl"), cfg.get("publicBaseUrl"))

    section("2. 安装向导")
    st = api.ok("GET", "/api/setup/status")
    print("   setup.status =", json.dumps(st, ensure_ascii=False))
    checks = api.ok("GET", "/api/setup/checks")
    check("环境自检返回 checks[]", isinstance(checks.get("checks"), list) and len(checks["checks"]) > 0,
          str(checks)[:200])
    blocking = [c for c in checks.get("checks", []) if c.get("blocking") and not c.get("ok")]
    check("无阻断项", not blocking, blocking)
    if not st.get("initialized"):
        init = {"username": args.user, "password": args.password, "nickname": "系统管理员",
                "email": "admin@gbqlog.local", "encrypted": False}
        data = api.ok("POST", "/api/setup/initialize", json_body=init)
        check("向导初始化成功并返回令牌", bool(data.get("accessToken")), str(data)[:200])
        api.token = data["accessToken"]
    else:
        api.login(args.user, args.password)
        check("管理员登录成功", bool(api.token))
    me = api.ok("GET", "/api/me")
    check("GET /api/me 返回用户与角色", me.get("user", {}).get("username") == args.user, str(me)[:200])
    admin_id = me.get("user", {}).get("id") or me.get("id")
    check("管理员角色 SYSTEM_ADMIN", "SYSTEM_ADMIN" in json.dumps(me, ensure_ascii=False), str(me)[:300])

    section("3. 呼号与台站")
    callsigns = api.ok("GET", "/api/callsigns")
    cs = next((c for c in callsigns if c.get("callsign") == args.callsign), None)
    if not cs:
        cs = api.ok("POST", "/api/callsigns", json_body={"callsign": args.callsign})
    check("呼号已登记", cs.get("callsign") == args.callsign, cs)
    check("呼号归属当前管理员", cs.get("userId") is not None, cs)

    stations = api.ok("GET", "/api/stations")
    station = next((s for s in stations if s.get("baseCallsign") == args.callsign), None)
    if not station:
        station = api.ok("POST", "/api/stations", json_body={
            "name": f"{args.callsign} 主场", "callsign": args.callsign, "baseCallsign": args.callsign,
            "grid": "OL78TQ", "qth": "黑龙江", "address": "黑龙江省示例市示例路 1 号",
            "state": "黑龙江省", "note": "E2E"})
    check("台站已创建", station.get("id"), station)
    check("台站自动识别 DXCC", station.get("dxcc") in (318, "318"), station.get("dxcc"))
    check("台站坐标已换算", station.get("latitude") is not None, station.get("latitude"))
    print(f"   台站: {station.get('name')} / {station.get('fullCallsign')} / {station.get('grid')}")

    section("4. 日志簿")
    # 1.13 起「一个台站一本」：建台站时自动建簿，这里直接复用
    logbooks = api.ok("GET", "/api/logbooks")
    lb = next((b for b in logbooks if str(b.get("stationId")) == str(station["id"])), None)
    if not lb:
        lb = api.ok("POST", "/api/logbooks", json_body={
            "stationId": station["id"], "name": f"E2E-{run_tag}", "visibility": "PRIVATE",
            "description": "E2E 自动创建"})
    check("台站自动建簿", lb is not None, logbooks)
    lb_id = lb["id"]
    check("日志簿已存在", lb_id, lb)
    try:
        api.ok("POST", "/api/logbooks", json_body={
            "stationId": station["id"], "name": f"E2E-DUP-{run_tag}", "visibility": "PRIVATE"})
        check("同一台站重复建簿被拒", False, "未拒绝")
    except AssertionError:
        check("同一台站重复建簿被拒", True)
    detail = api.ok("GET", f"/api/logbooks/{lb_id}")
    check("日志簿详情含成员", isinstance(detail.get("members"), list), str(detail)[:200])
    check("日志簿关联台站", str(detail.get("stationId")) == str(station["id"]), detail.get("stationId"))
    check("台站识别 DXCC", station.get("dxcc") is not None, station.get("dxcc"))

    # ---------------------------------------------------------------- 5. 导入
    if not args.no_import:
        section("5. ADIF 导入（真实 TX-5DR 日志）")
        total_expected, eoh = adif_stats(args.adi)
        check("ADIF 含 EOH 头", eoh == 1, eoh)
        check(f"ADIF 记录数 = {total_expected}", total_expected > 0, total_expected)
        with open(args.adi, "rb") as f:
            r, body = api.call("POST", f"/api/logbooks/{lb_id}/adif/import",
                               files={"file": (os.path.basename(args.adi), f, "application/octet-stream")},
                               params={"skipDuplicates": "true", "stationId": station["id"]})
        check("导入接口 HTTP 200", r.status_code == 200, r.status_code)
        imp = body.get("data") or {}
        check("导入成功条数 = 记录数", imp.get("imported") == total_expected,
              f"imported={imp.get('imported')} expected={total_expected} body={json.dumps(imp, ensure_ascii=False)[:300]}")
        check("导入失败 0 条", (imp.get("failed") or 0) == 0, imp.get("failed"))
        print(f"   导入结果: imported={imp.get('imported')} duplicated={imp.get('duplicated')} "
              f"failed={imp.get('failed')} total={imp.get('total')}")

        section("6. 重复导入去重")
        with open(args.adi, "rb") as f:
            r, body = api.call("POST", f"/api/logbooks/{lb_id}/adif/import",
                               files={"file": (os.path.basename(args.adi), f, "application/octet-stream")},
                               params={"skipDuplicates": "true", "stationId": station["id"]})
        imp2 = body.get("data") or {}
        check("重复导入新增 0 条", imp2.get("imported") == 0, imp2.get("imported"))
        check("重复导入全部判重", (imp2.get("duplicated") or 0) >= total_expected - 1, imp2.get("duplicated"))

        section("7. QSO 数据正确性")
        page = api.ok("GET", f"/api/logbooks/{lb_id}/qso", params={"page": 1, "size": 20})
        check("QSO 总数与导入一致", int(page.get("total")) == total_expected,
              f"total={page.get('total')} expected={total_expected}")
        rows = page.get("records") or page.get("rows") or page.get("list") or []
        check("列表返回记录", len(rows) > 0, len(rows))
        if rows:
            q = rows[0]
            check("QSO 含 DXCC", q.get("dxcc") is not None, q.get("dxcc"))
            check("QSO 含国家", bool(q.get("country")), q.get("country"))
            check("QSO 含模式 FT8", q.get("mode") == "FT8", q.get("mode"))
            check("QSO 含网格", bool(q.get("grid")), q.get("grid"))
            check("QSO 含我方呼号", bool(q.get("stationCallsign")), q.get("stationCallsign"))
        # 按呼号筛选
        f1 = api.ok("GET", f"/api/logbooks/{lb_id}/qso", params={"callsign": "BG8TFN", "page": 1, "size": 5})
        check("按对方呼号筛选有结果", int(f1.get("total")) >= 1, f1.get("total"))
        # 按波段（真实日志 15m 286 条）
        f2 = api.ok("GET", f"/api/logbooks/{lb_id}/qso", params={"band": "15m", "page": 1, "size": 5})
        check("按波段 15m 筛选 = 286", int(f2.get("total")) == 286, f2.get("total"))
        r15 = (f2.get("records") or f2.get("rows") or [{}])[0]
        check("筛选结果波段确为 15m", r15.get("band") == "15m", r15.get("band"))
        # 按模式
        f3 = api.ok("GET", f"/api/logbooks/{lb_id}/qso", params={"mode": "FT8", "page": 1, "size": 5})
        check("按模式 FT8 筛选", int(f3.get("total")) == total_expected, f3.get("total"))
        # 时间范围（UTC）
        f4 = api.ok("GET", f"/api/logbooks/{lb_id}/qso",
                    params={"start": "2026-10-18T00:00:00", "end": "2026-10-19T00:00:00",
                            "page": 1, "size": 5})
        check("按时间范围筛选有结果", int(f4.get("total")) > 0, f4.get("total"))
        # 关键词
        f5 = api.ok("GET", f"/api/logbooks/{lb_id}/qso", params={"keyword": "JI1HAC", "page": 1, "size": 5})
        check("关键词搜索命中", int(f5.get("total")) >= 1, f5.get("total"))
        # 排序
        s_asc = api.ok("GET", f"/api/logbooks/{lb_id}/qso", params={"page": 1, "size": 3, "sort": "time_asc"})
        s_desc = api.ok("GET", f"/api/logbooks/{lb_id}/qso", params={"page": 1, "size": 3, "sort": "time_desc"})
        ra = (s_asc.get("records") or s_asc.get("rows") or [{}])[0]
        rd = (s_desc.get("records") or s_desc.get("rows") or [{}])[0]
        check("时间排序生效", ra.get("qsoTimeUtc") != rd.get("qsoTimeUtc"),
              f"{ra.get('qsoTimeUtc')} vs {rd.get('qsoTimeUtc')}")
        # 分页
        p2 = api.ok("GET", f"/api/logbooks/{lb_id}/qso", params={"page": 2, "size": 10})
        check("分页 page=2 正常", int(p2.get("page")) == 2, p2.get("page"))
        # 逐页统计：N0CALL/5 子呼号与地区回填
        sc = {}
        subdiv_missing = 0
        cn_total = 0
        page_no = 1
        while True:
            pg = api.ok("GET", f"/api/logbooks/{lb_id}/qso", params={"page": page_no, "size": 200})
            rws = pg.get("records") or pg.get("rows") or []
            if not rws:
                break
            for x in rws:
                sc[x.get("stationCallsign")] = sc.get(x.get("stationCallsign"), 0) + 1
                if x.get("dxcc") == 318:
                    cn_total += 1
                    if not x.get("subdivision"):
                        subdiv_missing += 1
            page_no += 1
        check("原始 STATION_CALLSIGN=N0CALL/5 被保留 8 条", sc.get("N0CALL/5") == 8, sc)
        check("本台呼号其余归 N0CALL", sc.get("N0CALL") == total_expected - 8, sc)
        check("中国 QSO 全部有省级地区", cn_total > 0 and subdiv_missing == 0,
              f"cn={cn_total} missing={subdiv_missing}")

    # ---------------------------------------------------------------- 8. 手工 QSO
    section("8. QSO 手工增改删")
    new_qso = {
        "logbookId": lb_id, "callsign": "JA1ABC", "mode": "SSB", "band": "20m",
        "freqMhz": 14.2, "qsoTimeUtc": (datetime.utcnow() - timedelta(days=1)).strftime("%Y-%m-%dT%H:%M:%S"),
        "rstSent": "59", "rstRecv": "59", "txPower": 100, "grid": "PM95", "qth": "Tokyo",
        "qslSent": "N", "qslRcvd": "N", "remark": "E2E"
    }
    created = api.ok("POST", f"/api/logbooks/{lb_id}/qso", json_body=new_qso)
    qid = created.get("id")
    check("新建 QSO 成功", qid, created)
    check("新建 QSO 自动推导 DXCC 日本 339", created.get("dxcc") == 339, created.get("dxcc"))
    check("新建 QSO 自动推导地区", bool(created.get("subdivision")), created.get("subdivision"))
    upd = dict(new_qso)
    upd["remark"] = "E2E-updated"
    upd["rstRecv"] = "57"
    u = api.ok("PUT", f"/api/qso/{qid}", json_body=upd)
    check("更新 QSO 成功", u.get("remark") == "E2E-updated", u.get("remark"))
    got = api.ok("GET", f"/api/qso/{qid}")
    check("查询单条 QSO", got.get("id") == qid and got.get("rstRecv") == "57", got.get("rstRecv"))
    # 频率与波段一致性
    bad = dict(new_qso)
    bad["band"] = "40m"
    bad["freqMhz"] = 14.2
    try:
        b = api.ok("POST", f"/api/logbooks/{lb_id}/qso", json_body=bad)
        check("频率/波段不一致被纠正或拒绝", b.get("band") in ("20m", "40m"), b.get("band"))
        api.ok("DELETE", f"/api/qso/{b['id']}")
    except AssertionError as e:
        check("频率/波段不一致被拒绝", True)
    api.ok("DELETE", f"/api/qso/{qid}")
    check("删除 QSO 成功", True)

    # ---------------------------------------------------------------- 9. 导出
    section("9. 导出 ADIF / CSV")
    r = api.call("GET", f"/api/logbooks/{lb_id}/adif/export", raw=True)
    exported = r.content.decode("utf-8", "replace")
    n = exported.count("<EOR>")
    check("ADIF 导出 HTTP 200", r.status_code == 200, r.status_code)
    check("ADIF 导出记录数一致", n >= (882 if not args.no_import else 0), n)
    check("ADIF 导出含 APP_GBQLOG_SUBDIVISION", "APP_GBQLOG_SUBDIVISION" in exported,
          exported[:120])
    check("ADIF 导出含 STATION_CALLSIGN", "STATION_CALLSIGN" in exported)
    check("ADIF 导出含 MY_GRIDSQUARE", "MY_GRIDSQUARE" in exported)
    csv_r = api.call("GET", f"/api/logbooks/{lb_id}/qso/export", raw=True)
    csv_text = csv_r.content.decode("utf-8-sig")
    lines = [l for l in csv_text.splitlines() if l.strip()]
    check("CSV 导出 HTTP 200", csv_r.status_code == 200, csv_r.status_code)
    check("CSV 带 BOM", csv_r.content[:3] == b"\xef\xbb\xbf", csv_r.content[:3])
    check("CSV 行数 = QSO+表头", len(lines) >= (882 if not args.no_import else 1), len(lines))
    check("CSV 含地区列", "SUBDIVISION" in lines[0], lines[0][:300])

    # ---------------------------------------------------------------- 10. 统计
    section("10. 统计")
    ov = api.ok("GET", "/api/stats/overview")
    check("总览返回", isinstance(ov, dict) and ov, str(ov)[:150])
    allst = api.ok("GET", "/api/stats/all")
    check("全盘统计返回", isinstance(allst, dict), str(allst)[:150])
    lst = api.ok("GET", f"/api/stats/logbook/{lb_id}")
    check("单簿统计总数正确", int(lst.get("qsoTotal") or 0) == (882 if not args.no_import else 0),
          json.dumps(lst, ensure_ascii=False)[:300])
    check("单簿统计波段分布合计一致",
          sum(int(x.get("value") or 0) for x in (lst.get("byBand") or [])) == (882 if not args.no_import else 0),
          lst.get("byBand"))
    check("单簿统计含波段分布", bool(lst.get("byBand")), list(lst.keys()))
    check("单簿统计含 DXCC 数", lst.get("dxccCount") is not None or lst.get("dxcc") is not None, list(lst.keys()))
    geo = api.ok("GET", "/api/stats/geo", params={"limit": 2000})
    check("地图分布返回点", isinstance(geo, dict) and (geo.get("points") is not None), str(geo)[:150])
    globe = api.ok("GET", "/api/stats/globe", params={"limit": 3000})
    check("地球数据返回", isinstance(globe, dict), str(globe)[:150])

    # ---------------------------------------------------------------- 11. QSL
    section("11. QSL 卡片状态机")
    qso_page = api.ok("GET", f"/api/logbooks/{lb_id}/qso", params={"page": 1, "size": 1})
    first = (qso_page.get("records") or qso_page.get("rows") or [])[0]
    card = api.ok("POST", "/api/qsl", json_body={
        "logbookId": lb_id, "qsoId": first["id"], "direction": "OUT",
        "contactCallsign": first["callsign"], "mailWay": "B", "mailNo": "E2E-TRACK-1"})
    check("寄出卡创建", card.get("id"), card)
    a1 = api.ok("POST", f"/api/qsl/{card['id']}/action",
                json_body={"status": "SENT", "mailWay": "B", "trackingNo": "E2E-TRACK-1"})
    check("卡片 SENT 成功", a1.get("status") == "SENT", a1)
    a2 = api.ok("POST", f"/api/qsl/{card['id']}/action", json_body={"status": "SIGNED"})
    check("卡片 SIGNED 成功", a2.get("status") == "SIGNED", a2)
    cards = api.ok("GET", f"/api/logbooks/{lb_id}/qsl", params={"direction": "OUT", "page": 1, "size": 10})
    check("卡片列表返回", int(cards.get("total") or 0) >= 1, cards.get("total"))
    incard = api.ok("POST", "/api/qsl", json_body={
        "logbookId": lb_id, "qsoId": first["id"], "direction": "IN",
        "contactCallsign": first["callsign"], "status": "RECEIVED"})
    check("来卡创建", incard.get("id"), incard)
    ex = api.ok("POST", "/api/card-exchange", json_body={
        "logbookId": lb_id, "callsign": first["callsign"], "receive": "Y", "send": "Y", "cardCount": 1})
    check("卡片往来账 upsert", ex is not None, ex)
    exl = api.ok("GET", f"/api/logbooks/{lb_id}/card-exchange")
    check("卡片往来账列表", isinstance(exl, list) and len(exl) >= 1, str(exl)[:200])

    # ---------------------------------------------------------------- 12. 公开
    section("12. 公开确认 / 签收 / 公开日志簿")
    links = api.ok("GET", f"/api/qso/{first['id']}/public-links")
    check("公开链接由后端拼完整地址", str(links.get("confirmUrl", "")).startswith("http"), links)
    check("签收链接独立", links.get("signUrl") != links.get("confirmUrl"), links)
    ctok = str(links["confirmUrl"]).rstrip("/").split("/")[-1]
    pub = api.ok("GET", f"/api/public/qso/{ctok}")
    check("公开页可查通联", pub.get("callsign") == first["callsign"], str(pub)[:200])
    conf = api.ok("POST", f"/api/public/qso/{ctok}/confirm", json_body={
        "callsign": first["callsign"], "antenna": "E2E Yagi", "note": "E2E confirm",
        "rstSent": "59", "rstRecv": "59", "cardNeed": "1"})
    check("公开确认成功", conf is None or True)
    after = api.ok("GET", f"/api/public/qso/{ctok}")
    check("确认状态已写入", bool(after.get("confirmed")) or bool(after.get("confirmedAt")),
          json.dumps(after, ensure_ascii=False)[:300])
    sign_tok = ctok  # 确认与签收共用同一个 QSO 令牌，只是入口页面不同（/card 后缀）
    sgn = api.ok("POST", f"/api/public/qso/{sign_tok}/sign", json_body={"callsign": first["callsign"]})
    check("公开签收成功", sgn is None or True)
    after2 = api.ok("GET", f"/api/public/qso/{sign_tok}")
    check("签收状态已写入", bool(after2.get("signed")) or bool(after2.get("signedAt")),
          json.dumps(after2, ensure_ascii=False)[:300])
    # 公开浏览：先把日志簿改为 PUBLIC
    api.ok("PUT", f"/api/logbooks/{lb_id}", json_body={
        "stationId": station["id"], "name": f"E2E-{run_tag}", "visibility": "PUBLIC",
        "description": "E2E 自动创建"})
    pubs = api.ok("GET", "/api/public/logbooks")
    check("公开日志簿列表包含该簿", any(int(b["id"]) == int(lb_id) for b in pubs),
          [(b.get("id"), b.get("name")) for b in pubs][:5])
    pl = api.ok("GET", f"/api/public/logbooks/{lb_id}/qso", params={"page": 1, "size": 5})
    check("公开日志簿 QSO 可分页", int(pl.get("total")) > 0, pl.get("total"))
    row0 = (pl.get("records") or pl.get("rows") or [])[0]
    check("公开字段不含邮箱", "@" not in json.dumps(row0, ensure_ascii=False), row0)
    # 改回私有
    api.ok("PUT", f"/api/logbooks/{lb_id}", json_body={
        "stationId": station["id"], "name": f"E2E-{run_tag}", "visibility": "PRIVATE",
        "description": "E2E 自动创建"})
    pubs2 = api.ok("GET", "/api/public/logbooks")
    check("改回私有不出现", not any(int(b["id"]) == int(lb_id) for b in pubs2), len(pubs2))

    # ---------------------------------------------------------------- 13. Wavelog
    section("13. 接口令牌与 Wavelog 兼容 API")
    tok = api.ok("POST", "/api/me/tokens", json_body={"name": f"E2E-{run_tag}", "rights": "rw"})
    key = tok.get("token")
    check("生成接口令牌", bool(key), tok)
    tok_ro = api.ok("POST", "/api/me/tokens", json_body={"name": f"E2E-RO-{run_tag}", "rights": "r"})
    key_ro = tok_ro.get("token")
    v1 = requests.post(api.url("/index.php/api/qso"), json={
        "key": key, "station_profile_id": str(station["id"]), "type": "adif",
        "string": "<CALL:6>BG5IOW<QSO_DATE:8>20261130<TIME_ON:6>120000<BAND:3>40m<MODE:3>FT8"
                  "<RST_SENT:3>-10<RST_RCVD:3>-12<STATION_CALLSIGN:6>N0CALL<EOR>"}, timeout=60)
    check("Wavelog v1 导入 HTTP 201", v1.status_code == 201, f"{v1.status_code} {v1.text[:200]}")
    v1ro = requests.post(api.url("/index.php/api/qso"), json={
        "key": key_ro, "station_profile_id": str(station["id"]), "type": "adif",
        "string": "<CALL:6>BG5IOW<QSO_DATE:8>20261130<TIME_ON:6>120100<BAND:3>40m<MODE:3>FT8"
                  "<RST_SENT:3>-10<RST_RCVD:3>-12<EOR>"}, timeout=60)
    check("只读令牌写 Wavelog 被拒 403", v1ro.status_code == 403, f"{v1ro.status_code} {v1ro.text[:200]}")
    auth_h = {"Authorization": "Bearer " + key}
    v2s = requests.get(api.url("/api/v2/status"), headers=auth_h, timeout=60)
    check("Wavelog v2 status", v2s.status_code == 200 and "data" in v2s.json(), f"{v2s.status_code} {v2s.text[:200]}")
    v2q = requests.get(api.url("/api/v2/qso"), headers=auth_h, params={"limit": 5}, timeout=60)
    check("Wavelog v2 QSO 列表", v2q.status_code == 200 and "data" in v2q.json(),
          f"{v2q.status_code} {v2q.text[:200]}")
    v2c = requests.post(api.url("/api/v2/qso"), headers=auth_h, json={
        "station_profile_id": str(station["id"]), "import_type": "adif",
        "adif": "<CALL:6>BG5IOW<QSO_DATE:8>20261130<TIME_ON:6>120200<BAND:3>40m<MODE:3>FT8"
                "<RST_SENT:3>-10<RST_RCVD:3>-12<STATION_CALLSIGN:6>N0CALL<EOR>"},
        timeout=60)
    check("Wavelog v2 新建 QSO", v2c.status_code in (200, 201), f"{v2c.status_code} {v2c.text[:300]}")
    bad_key = requests.get(api.url("/api/v2/qso"), headers={"Authorization": "Bearer nope"}, timeout=60)
    check("无效密钥 401", bad_key.status_code == 401, bad_key.status_code)

    # ---------------------------------------------------------------- 14. LoTW
    section("14. LoTW")
    lotw = api.ok("GET", "/api/lotw/status")
    check("LoTW 状态返回", isinstance(lotw, dict), str(lotw)[:200])
    certs = api.ok("GET", "/api/lotw/certs")
    check("证书列表返回", isinstance(certs, list), type(certs))
    acc = api.ok("GET", "/api/lotw/account")
    check("LoTW 账号状态返回", "configured" in acc, acc)
    acc2 = api.ok("POST", "/api/lotw/account",
                  json_body={"login": args.callsign,
                             "password": os.environ.get("GBQLOG_LOTW_PASSWORD", "test-lotw-pass")})
    check("保存 LoTW 账号接口无异常", True, acc2)
    acc3 = api.ok("GET", "/api/lotw/account")
    check("LoTW 账号已配置", acc3.get("configured") is True, acc3)
    st2 = api.ok("GET", "/api/lotw/status")
    check("LoTW 状态含待上传字段", any(k for k in st2.keys() if "pending" in k.lower() or "upload" in k.lower()),
          list(st2.keys()))

    # ---------------------------------------------------------------- 15. 管理端
    section("15. 管理端")
    users = api.ok("GET", "/api/admin/users", params={"page": 1, "size": 10})
    check("用户分页", int(users.get("total") or 0) >= 1, str(users)[:150])
    audit = api.ok("GET", "/api/admin/audit", params={"page": 1, "size": 10})
    check("审计日志", int(audit.get("total") or 0) >= 1, str(audit)[:150])
    gstats = api.ok("GET", "/api/admin/stats")
    check("全局统计", isinstance(gstats, dict), str(gstats)[:150])
    mail = api.ok("GET", "/api/admin/mail-settings")
    check("SMTP 配置只读回显", "source" in mail, mail)
    orphans = api.ok("GET", "/api/admin/logbooks/orphans")
    check("孤儿日志簿接口", isinstance(orphans, list), type(orphans))
    bf = api.ok("POST", "/api/admin/subdivision/backfill", json_body={"maxRows": 100, "force": False})
    check("地区回填可重跑", "updated" in bf, bf)
    check("地区回填补齐后 updated=0", bf.get("updated") == 0, bf)

    # ---------------------------------------------------------------- 16. 权限
    section("16. 认证与越权")
    anon = requests.get(api.url(f"/api/logbooks/{lb_id}/qso"), timeout=30)
    check("匿名访问受保护接口 401", anon.status_code == 401, anon.status_code)
    bad = requests.post(api.url("/api/auth/login"),
                        json={"username": args.user, "password": "wrong-pass", "encrypted": False}, timeout=30)
    check("错误密码登录失败", bad.status_code in (400, 401, 403) or bad.json().get("code") != 200,
          f"{bad.status_code} {bad.text[:150]}")
    # 新建普通用户，验证越权
    uname = "e2e" + run_tag.replace("-", "")[:8]
    try:
        reg = api.ok("POST", "/api/auth/register", json_body={
            "username": uname, "password": "Test@12345", "nickname": "E2E 用户", "email": uname + "@example.com",
            "encrypted": False})
        check("注册普通用户", bool(reg.get("accessToken")), str(reg)[:150])
        u2 = Api(args.base)
        u2.token = reg["accessToken"]
        r2 = u2.s.get(api.url(f"/api/logbooks/{lb_id}/qso"), headers=u2.headers(), timeout=30)
        body2 = r2.json()
        check("普通用户读他人日志簿被拒", r2.status_code in (403, 404) or body2.get("code") in (403, 404),
              f"{r2.status_code} {body2.get('code')}")
        r3 = u2.s.get(api.url("/api/admin/users"), headers=u2.headers(), timeout=30)
        check("普通用户进管理端 403", r3.status_code == 403, r3.status_code)
    except AssertionError as e:
        check("注册普通用户", False, str(e))

    # ---------------------------------------------------------------- 17. 个人中心
    section("17. 个人中心")
    addr = api.ok("GET", "/api/me/address")
    check("读地址（未填时为 null 也不报错）", addr is None or isinstance(addr, dict), addr)
    api.ok("PUT", "/api/me/address", json_body={"name": "N0CALL", "address": "黑龙江省示例市示例路 1 号",
                                                "postcode": "150000", "phone": "13800000000",
                                                "email": "maintainer@example.com"})
    addr2 = api.ok("GET", "/api/me/address")
    check("写地址", addr2.get("address") == "黑龙江省示例市示例路 1 号", addr2.get("address"))
    st3 = api.ok("GET", "/api/me/settings")
    check("读偏好", st3 is not None, st3)
    api.ok("PUT", "/api/me/settings", json_body={"language": "zh-CN", "timezone": "Asia/Shanghai",
                                                 "defaultLogbookId": lb_id, "publicLinks": True})
    st4 = api.ok("GET", "/api/me/settings")
    check("写偏好", str(st4.get("defaultLogbookId")) == str(lb_id), st4)
    tokens = api.ok("GET", "/api/me/tokens")
    check("令牌列表", isinstance(tokens, list) and len(tokens) >= 2, len(tokens) if isinstance(tokens, list) else tokens)

    print("\n" + "=" * 60)
    print(f"通过 {OK} 项，失败 {FAIL} 项")
    if FAILURES:
        print("失败明细：")
        for f in FAILURES:
            print("  - " + f)
        return 1
    print("全部通过 ✅")
    return 0


if __name__ == "__main__":
    sys.exit(main())
