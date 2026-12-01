#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
GBQlog 端到端冒烟测试（Docker / 本地部署均可）

覆盖范围：
  1. 管理员登录
  2. 呼号申请 → 审核 → 建台 → 建日志簿（若尚未存在）
  3. 写入一条 QSO（含对方天馈）
  4. 公开页读取：确认与签收两组状态都必须存在且彼此独立
  5. 通联确认：只写 confirmed_at / confirm_source / confirm_note / peer_antenna / card_need
     —— 绝不能顺带把卡片标记为已签收
  6. 卡片签收：只写 signed_at / qsl_rcvd / qsl_rcvd_via
     —— 绝不能改写通联确认状态
  7. ADIF 导出：对方天馈走标准 <ANTENNA>，确认/签收走 APP_GBQLOG_* 自定义扩展

用法：
  GBQLOG_PASSWORD='***' python tools/smoke_e2e.py
  python tools/smoke_e2e.py --base http://localhost:8088 --user admin --password '***'

注意：密码没有默认值，必须显式给出，避免把部署口令写进仓库。
"""

import argparse
import datetime
import json
import os
import sys
import urllib.error
import urllib.parse
import urllib.request

PASSED = []
FAILED = []


def _opener():
    # 显式禁用系统代理：本机 localhost 访问若走代理会 502
    return urllib.request.build_opener(urllib.request.ProxyHandler({}))


OPENER = _opener()


def call(base, method, path, body=None, token=None):
    """发起请求，返回 (http_status, 解析后的 JSON 或原始文本)。"""
    url = base.rstrip("/") + path
    data = None
    headers = {"Accept": "application/json"}
    if body is not None:
        data = json.dumps(body, ensure_ascii=False).encode("utf-8")
        headers["Content-Type"] = "application/json; charset=utf-8"
    if token:
        headers["Authorization"] = "Bearer " + token
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with OPENER.open(req, timeout=30) as resp:
            raw = resp.read().decode("utf-8", "replace")
            status = resp.status
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8", "replace")
        status = e.code
    try:
        return status, json.loads(raw)
    except json.JSONDecodeError:
        return status, raw


def call_multipart(base, path, fields, token=None):
    """以 multipart/form-data 提交纯文本字段（用于 ADIF 导入的 content 参数）。"""
    boundary = "----GBQlogSmokeBoundary7MA4YWxkTrZu0gW"
    chunks = []
    for k, v in fields.items():
        chunks.append("--%s\r\nContent-Disposition: form-data; name=\"%s\"\r\n\r\n%s\r\n"
                      % (boundary, k, v))
    chunks.append("--%s--\r\n" % boundary)
    body = "".join(chunks).encode("utf-8")
    headers = {
        "Content-Type": "multipart/form-data; boundary=%s" % boundary,
        "Accept": "application/json",
    }
    if token:
        headers["Authorization"] = "Bearer " + token
    req = urllib.request.Request(base.rstrip("/") + path, data=body, headers=headers, method="POST")
    try:
        with OPENER.open(req, timeout=60) as resp:
            raw = resp.read().decode("utf-8", "replace")
            status = resp.status
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8", "replace")
        status = e.code
    try:
        return status, json.loads(raw)
    except json.JSONDecodeError:
        return status, raw


def check(name, cond, detail=""):
    if cond:
        PASSED.append(name)
        print("  [PASS] %s" % name)
    else:
        FAILED.append(name)
        print("  [FAIL] %s  %s" % (name, detail))


def api(base, method, path, body=None, token=None, name=None):
    """调用业务接口：要求 HTTP 2xx 且 code==200。"""
    status, res = call(base, method, path, body, token)
    ok = 200 <= status < 300 and isinstance(res, dict) and res.get("code") == 200
    if name:
        check(name, ok, "http=%s body=%s" % (status, str(res)[:300]))
    if not ok:
        raise SystemExit("接口失败：%s %s -> http=%s %s" % (method, path, status, str(res)[:500]))
    return res.get("data")


def ensure_logbook(base, token):
    """优先复用已有日志簿；没有则走完整开通流程。"""
    logbooks = api(base, "GET", "/api/logbooks", None, token)
    if logbooks:
        lb = logbooks[0]
        return lb["id"], lb.get("stationId")

    print("  · 尚无日志簿，执行开通流程")
    call(base, "POST", "/api/callsigns/apply", {"callsign": "N0CALL"}, token)
    apps = api(base, "GET", "/api/callsigns/applications?status=PENDING", None, token)
    for app in apps or []:
        if str(app.get("callsign", "")).upper() == "N0CALL":
            api(base, "POST", "/api/callsigns/applications/%s/review" % app["id"],
                {"status": "APPROVED", "remark": "冒烟测试"}, token)
            break
    station = api(base, "POST", "/api/stations", {
        "name": "冒烟测试台站", "callsign": "N0CALL", "grid": "OL78VR",
        "latitude": 29.208333, "longitude": 116.75, "qth": "江西省南昌市",
    }, token)
    lb = api(base, "POST", "/api/logbooks", {
        "stationId": station["id"], "name": "冒烟测试日志", "visibility": "PRIVATE",
    }, token)
    return lb["id"], station["id"]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", default=os.environ.get("GBQLOG_BASE", "http://localhost:8088"))
    ap.add_argument("--user", default=os.environ.get("GBQLOG_USER", "admin"))
    ap.add_argument("--password", default=os.environ.get("GBQLOG_PASSWORD", ""),
                    help="管理员密码；不提供默认值，可用 GBQLOG_PASSWORD 环境变量")
    args = ap.parse_args()
    if not args.password:
        ap.error("缺少 --password（或设置 GBQLOG_PASSWORD 环境变量）")
    base = args.base

    print("=== GBQlog 端到端冒烟测试 @ %s" % base)

    # 1. 登录
    print("\n[1] 登录")
    tok = api(base, "POST", "/api/auth/login",
              {"username": args.user, "password": args.password, "encrypted": False},
              None, "管理员登录成功")["accessToken"]

    # 2. 日志簿
    print("\n[2] 日志簿")
    logbook_id, _ = ensure_logbook(base, tok)
    check("取得日志簿 id=%s" % logbook_id, logbook_id is not None)

    # 3. 写入 QSO
    print("\n[3] 写入 QSO")
    qso = api(base, "POST", "/api/logbooks/%s/qso" % logbook_id, {
        "logbookId": logbook_id,
        "callsign": "JA1ABC",
        "mode": "FT8",
        "qsoTimeUtc": "2026-10-18T06:30:00",
        "freqMhz": 7.074,
        "rstSent": "599",
        "rstRecv": "599",
        "antenna": "GP 7MHz",          # 本方天馈 -> MY_ANTENNA
        "peerAntenna": "DP 40m",       # 对方天馈 -> ANTENNA
    }, tok, "QSO 创建成功")
    pub_token = qso.get("publicToken")
    check("返回公开令牌", bool(pub_token))
    check("波段自动推导为 40m", qso.get("band") == "40m", str(qso.get("band")))

    # 4. 公开页初始状态
    print("\n[4] 公开页初始状态")
    view = api(base, "GET", "/api/public/qso/%s" % pub_token, None, None)
    # 字符串类字段必须恒定存在（后端已把 null 兜底成空串）；
    # 时间类字段未发生时为 null，被全局 non_null 策略省略，因此单独校验。
    confirm_keys = ["confirmed", "confirmSource", "confirmNote", "cardNeed"]
    sign_keys = ["signed", "qslSent", "qslRcvd", "qslRcvdVia"]
    check("确认组字段齐全", all(k in view for k in confirm_keys),
          "缺少 %s" % [k for k in confirm_keys if k not in view])
    check("签收组字段齐全", all(k in view for k in sign_keys),
          "缺少 %s" % [k for k in sign_keys if k not in view])
    check("初始未确认", view.get("confirmed") is False, str(view.get("confirmed")))
    check("初始未签收", view.get("signed") is False, str(view.get("signed")))

    # 5. 通联确认
    print("\n[5] 通联确认（不应触碰卡片状态）")
    api(base, "POST", "/api/public/qso/%s/confirm" % pub_token, {
        "callsign": "JA1ABC",
        "rstSent": "59",
        "rstRecv": "58",
        "antenna": "Vertical 1/4λ",     # 对方填写的天馈 -> 覆盖 peer_antenna
        "note": "良好通联，73",
        "cardNeed": "Y",
    }, None, "确认接口返回成功")

    v2 = api(base, "GET", "/api/public/qso/%s" % pub_token, None, None)
    check("confirmed = true", v2.get("confirmed") is True, str(v2.get("confirmed")))
    check("confirmSource = PUBLIC_LINK", v2.get("confirmSource") == "PUBLIC_LINK", str(v2.get("confirmSource")))
    check("确认备注已留存", v2.get("confirmNote") == "良好通联，73", str(v2.get("confirmNote")))
    check("对方天馈已写入", v2.get("peerAntenna") == "Vertical 1/4λ", str(v2.get("peerAntenna")))
    check("cardNeed Y 归一化为 1", str(v2.get("cardNeed")) == "1", str(v2.get("cardNeed")))
    check("确认未把卡片标记为签收", v2.get("signed") is False, str(v2.get("signed")))
    check("确认未改写 QSL_RCVD", v2.get("qslRcvd") in (None, "", "N"), str(v2.get("qslRcvd")))

    # 时间基准：库里恒存 UTC，展示层才按浏览器时区换算。
    # 1.2.0 及更早后端用 LocalDateTime.now()（东八区）入库，前端再 +8，
    # 审计日志会整体跑到未来 8 小时 —— 这里直接拿接口返回值对 UTC 校验。
    ts = v2.get("confirmedAt")
    check("确认时间已返回", bool(ts), str(ts))
    if ts:
        try:
            got = datetime.datetime.fromisoformat(str(ts).replace("Z", "").replace("+00:00", ""))
            drift = (got - datetime.datetime.utcnow()).total_seconds()
            check("确认时间按 UTC 存储（|偏差| < 120s）", abs(drift) < 120, "偏差 %.0f 秒" % drift)
            check("确认时间没有被重复加 8 小时",
                  not (7 * 3600 < drift < 9 * 3600), "偏差 %.0f 秒，疑似本地时间入库" % drift)
        except ValueError:
            check("确认时间可解析", False, str(ts))

    # 6. 卡片签收
    print("\n[6] 卡片签收（不应改写确认状态）")
    api(base, "POST", "/api/public/qso/%s/sign" % pub_token, {
        "callsign": "JA1ABC", "qslVia": "B", "note": "卡片已签收",
    }, None, "签收接口返回成功")

    v3 = api(base, "GET", "/api/public/qso/%s" % pub_token, None, None)
    check("signed = true", v3.get("signed") is True, str(v3.get("signed")))
    check("signedAt 已写入", bool(v3.get("signedAt")), str(v3.get("signedAt")))
    check("QSL_RCVD = Y", v3.get("qslRcvd") == "Y", str(v3.get("qslRcvd")))
    check("QSL_RCVD_VIA = B", v3.get("qslRcvdVia") == "B", str(v3.get("qslRcvdVia")))
    check("签收未清除确认状态", v3.get("confirmed") is True, str(v3.get("confirmed")))
    check("签收未清除确认来源", v3.get("confirmSource") == "PUBLIC_LINK", str(v3.get("confirmSource")))
    check("签收未清除对方天馈", v3.get("peerAntenna") == "Vertical 1/4λ", str(v3.get("peerAntenna")))

    # 7. ADIF 导出
    print("\n[7] ADIF 导出")
    status, adif = call(base, "GET", "/api/logbooks/%s/adif/export" % logbook_id, None, tok)
    check("导出 HTTP 成功", 200 <= status < 300, "http=%s" % status)
    text = adif if isinstance(adif, str) else json.dumps(adif, ensure_ascii=False)
    check("含标准字段 <ANTENNA>", "<ANTENNA:" in text)
    check("对方天馈内容正确", "Vertical 1/4λ" in text or "DP 40m" in text)
    check("含 <MY_ANTENNA>（本方天馈）", "<MY_ANTENNA:" in text)
    check("含自定义 <APP_GBQLOG_CONFIRM_SOURCE>", "<APP_GBQLOG_CONFIRM_SOURCE:" in text)
    check("含自定义 <APP_GBQLOG_CONFIRM_AT>", "<APP_GBQLOG_CONFIRM_AT:" in text)
    check("含自定义 <APP_GBQLOG_CONFIRM_NOTE>", "<APP_GBQLOG_CONFIRM_NOTE:" in text)
    check("含自定义 <APP_GBQLOG_SIGNED_AT>", "<APP_GBQLOG_SIGNED_AT:" in text)
    check("含自定义 <APP_GBQLOG_CARD_NEED>", "<APP_GBQLOG_CARD_NEED:" in text)
    check("含 <QSL_RCVD:1>Y", "<QSL_RCVD:1>Y" in text)

    # 8. 卡片双向状态机（参考老版本 card.receive / card.send 语义并细化为状态机）
    print("\n[8] 卡片状态机")
    out_card = api(base, "POST", "/api/qsl", {
        "logbookId": logbook_id, "qsoId": qso.get("id"), "direction": "OUT",
    }, tok, "寄出卡创建成功（PENDING）")
    check("初始状态 PENDING", out_card.get("status") == "PENDING", str(out_card.get("status")))

    # 非法跳转必须被拒绝：PENDING 不能直接 SIGNED
    st, res = call(base, "POST", "/api/qsl/%s/action" % out_card["id"], {"status": "SIGNED"}, tok)
    check("非法跳转 PENDING→SIGNED 被拒绝",
          isinstance(res, dict) and res.get("code") == 400, "http=%s %s" % (st, str(res)[:200]))

    # 合法链路 PENDING → QUEUED → SENT → SIGNED
    c = api(base, "POST", "/api/qsl/%s/action" % out_card["id"], {"status": "QUEUED"}, tok, "PENDING → QUEUED")
    check("状态为 QUEUED", c.get("status") == "QUEUED", str(c.get("status")))
    c = api(base, "POST", "/api/qsl/%s/action" % out_card["id"],
            {"status": "SENT", "mailWay": "中国邮政挂号信函", "mailNo": "XA123456789CN",
             "trackingNo": "XA123456789CN", "qslVia": "B"}, tok, "QUEUED → SENT")
    check("状态为 SENT", c.get("status") == "SENT", str(c.get("status")))
    check("寄出时间已记录", bool(c.get("sentAt")), str(c.get("sentAt")))
    c = api(base, "POST", "/api/qsl/%s/action" % out_card["id"], {"status": "SIGNED"}, tok, "SENT → SIGNED")
    check("状态为 SIGNED", c.get("status") == "SIGNED", str(c.get("status")))

    # 来卡链路 EXPECTED → REQUESTED → RECEIVED → SIGNED
    in_card = api(base, "POST", "/api/qsl", {
        "logbookId": logbook_id, "qsoId": qso.get("id"), "direction": "IN",
    }, tok, "来卡创建成功（EXPECTED）")
    check("来卡初始状态 EXPECTED", in_card.get("status") == "EXPECTED", str(in_card.get("status")))
    api(base, "POST", "/api/qsl/%s/action" % in_card["id"], {"status": "REQUESTED"}, tok, "EXPECTED → REQUESTED")
    c = api(base, "POST", "/api/qsl/%s/action" % in_card["id"], {"status": "RECEIVED"}, tok, "REQUESTED → RECEIVED")
    check("来卡状态为 RECEIVED", c.get("status") == "RECEIVED", str(c.get("status")))
    c = api(base, "POST", "/api/qsl/%s/action" % in_card["id"],
            {"status": "SIGNED", "signedBy": "JA1ABC"}, tok, "RECEIVED → SIGNED")
    check("来卡状态为 SIGNED", c.get("status") == "SIGNED", str(c.get("status")))

    # 9. ADIF 容错导入（长度写错 + 波段由频率推导）
    print("\n[9] ADIF 容错导入")
    # 故意把 FREQ 的长度写成 9（实际 6 字节）：严格解析会把紧跟的 <BAND:3> 吞掉
    adif_sample = (
        "<ADIF_VER:5>3.1.4<PROGRAMID:6>TX5DR<EOH>\n"
        "<CALL:6>JA2XYZ<FREQ:9>21.074<BAND:3>15m<MODE:3>FT8"
        "<QSO_DATE:8>20261015<TIME_ON:6>123000<RST_SENT:3>-10<RST_RCVD:3>-12<EOR>\n"
    )
    st, res = call_multipart(base, "/api/logbooks/%s/adif/import" % logbook_id,
                             {"content": adif_sample, "skipDuplicates": "false"}, tok)
    ok = 200 <= st < 300 and isinstance(res, dict) and res.get("code") == 200
    check("容错导入请求成功", ok, "http=%s %s" % (st, str(res)[:300]))
    if ok:
        result = res.get("data") or {}
        check("导入 1 条", result.get("imported") == 1, str(result))
        preview = (result.get("preview") or [])
        row = preview[0] if preview else {}
        check("FREQ 未被错位（=21.074）",
              str(row.get("freqMhz", "")).startswith("21.074"), str(row.get("freqMhz")))
        check("BAND 未被吞（=15m）", row.get("band") == "15m", str(row.get("band")))

    # 10. 统计接口
    print("\n[10] 统计接口")
    allst = api(base, "GET", "/api/stats/all", None, tok, "全盘统计可用")
    check("全盘统计包含 qsoTotal", "qsoTotal" in allst, str(list(allst)[:10]))
    check("全盘统计包含确认率", "confirmRate" in allst, str(list(allst)[:10]))
    check("按波段分布非空", len(allst.get("byBand") or []) > 0, str(allst.get("byBand")))
    geo = api(base, "GET", "/api/stats/geo?limit=200", None, tok, "地图分布接口可用")
    check("地图接口返回 points", "points" in geo, str(list(geo)[:10]))
    check("地图接口返回家/网格汇总",
          "countries" in geo and "grids" in geo, str(list(geo)[:10]))
    mc = api(base, "GET", "/api/stats/map-config", None, tok, "底图配置接口可用")
    check("底图配置含 configured 标志", "configured" in mc, str(mc))

    # 11. 删除 QSO 必须级联删卡片
    print("\n[11] 删除 QSO 级联清理卡片")
    qso_id = qso.get("id")

    def cards_of(qid):
        """该 QSO 名下还剩多少张卡片（日志簿里可能有其他历史数据，不能看 total）。"""
        page = api(base, "GET", "/api/logbooks/%s/qsl?page=1&size=500" % logbook_id, None, tok)
        return [c for c in (page.get("records") or []) if str(c.get("qsoId")) == str(qid)]

    before_cards = cards_of(qso_id)
    check("删除前存在关联卡片（寄出+来卡）", len(before_cards) == 2, "count=%s" % len(before_cards))

    st, _ = call(base, "DELETE", "/api/qso/%s" % qso_id, None, tok)
    check("删除 QSO 成功", 200 <= st < 300, "http=%s" % st)

    after_cards = cards_of(qso_id)
    check("关联卡片已被同步删除", len(after_cards) == 0,
          "删除后仍有 %s 张" % len(after_cards))

    st, res = call(base, "GET", "/api/qso/%s" % qso_id, None, tok)
    gone = (200 <= st < 300 and isinstance(res, dict) and res.get("code") != 200) or st == 404
    check("QSO 已不可见", gone, "http=%s %s" % (st, str(res)[:200]))

    # 汇总
    print("\n=== 结果：%d 通过 / %d 失败" % (len(PASSED), len(FAILED)))
    if FAILED:
        for f in FAILED:
            print("  ✗ %s" % f)
        return 1
    print("  全部通过 ✔")
    return 0


if __name__ == "__main__":
    sys.exit(main())
