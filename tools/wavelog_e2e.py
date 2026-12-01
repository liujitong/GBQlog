#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Wavelog 兼容 API 端到端验证（对着真机跑，不用任何第三方库）。

覆盖：元信息 → 管理员登录 → 生成密钥 → v1 版本/台站/导入/导出/统计
      → 表单编码（含 PHP 数组写法）→ 错误状态码 → v2 列表/删除 → 清理。

用法：
    GBQLOG_BASE=http://localhost:8088 GBQLOG_USER=admin GBQLOG_PASSWORD='***' \
        python tools/wavelog_e2e.py
    也可以直接把三个值按顺序当参数传：python tools/wavelog_e2e.py <base> <user> <password>

注意：不提供任何默认密码，必须显式给出，避免把部署口令写进仓库。
"""
import json
import os
import sys
import urllib.error
import urllib.parse
import urllib.request

BASE = (sys.argv[1] if len(sys.argv) > 1 else os.environ.get("GBQLOG_BASE", "http://localhost:8088")).rstrip("/")
USER = sys.argv[2] if len(sys.argv) > 2 else os.environ.get("GBQLOG_USER", "admin")
PASSWORD = sys.argv[3] if len(sys.argv) > 3 else os.environ.get("GBQLOG_PASSWORD", "")

if not PASSWORD:
    sys.exit("缺少管理员密码：请设置 GBQLOG_PASSWORD 环境变量，或作为第 3 个参数传入。")

ok_count = 0
fail_count = 0


def call(method, path, body=None, token=None, header=None, expect=None):
    """发请求，返回 (状态码, 文本)。expect 给定时断言状态码。"""
    global ok_count, fail_count
    data = None
    headers = {}
    if body is not None:
        data = json.dumps(body).encode("utf-8")
        headers["Content-Type"] = "application/json"
    if token:
        headers["Authorization"] = "Bearer " + token
    if header:
        headers.update(header)

    req = urllib.request.Request(BASE + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            code, text = resp.status, resp.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as e:
        code, text = e.code, e.read().decode("utf-8", "replace")

    if expect is not None:
        if code == expect:
            ok_count += 1
            print("  [OK] %-6s %-46s -> %s" % (method, path[:46], code))
        else:
            fail_count += 1
            print("  [!!] %-6s %-46s -> %s (期望 %s)\n       %s" % (method, path[:46], code, expect, text[:300]))
    return code, text


def call_form(path, pairs, expect=None):
    """用 application/x-www-form-urlencoded 提交。

    Wavelog 的 API_Controller::_parse_request() 先读 $this->input->post()、再退回裸 JSON，
    所以正经的 Wavelog 服务器两种编码都收；这里要证明我们也是。
    pairs 用列表而不是 dict，因为 station_id[] 这类键需要重复出现。
    """
    global ok_count, fail_count
    data = urllib.parse.urlencode(pairs).encode("utf-8")
    headers = {"Content-Type": "application/x-www-form-urlencoded"}
    req = urllib.request.Request(BASE + path, data=data, headers=headers, method="POST")
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            code, text = resp.status, resp.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as e:
        code, text = e.code, e.read().decode("utf-8", "replace")

    if expect is not None:
        if code == expect:
            ok_count += 1
            print("  [OK] %-6s %-46s -> %s" % ("FORM", path[:46], code))
        else:
            fail_count += 1
            print("  [!!] %-6s %-46s -> %s (期望 %s)\n       %s"
                  % ("FORM", path[:46], code, expect, text[:300]))
    return code, text


def jget(text):
    return json.loads(text)


def section(title):
    print("\n== %s ==" % title)


print("目标：%s" % BASE)

# ---------------------------------------------------------------- 1. 元信息
section("1. 元信息")
code, text = call("GET", "/api/meta/config", expect=200)
cfg = jget(text)["data"]
print("  版本 = %s" % cfg.get("version"))
assert cfg.get("version", "").startswith("1.4"), "版本不是 1.4.x，镜像没换成功？"

code, text = call("GET", "/api/meta/wavelog-api", expect=200)
meta = jget(text)["data"]
print("  v1 = %s" % meta["v1BaseUrl"])
print("  v2 = %s" % meta["v2BaseUrl"])
print("  v2 短路径 = %s" % meta.get("v2ShortUrl"))

# ---------------------------------------------------------------- 2. 登录
section("2. 管理员登录")
code, text = call("POST", "/api/auth/login",
                  {"username": USER, "password": PASSWORD, "encrypted": False}, expect=200)
jwt = jget(text)["data"]["accessToken"]
print("  JWT 长度 = %d" % len(jwt))

# ---------------------------------------------------------------- 3. 生成密钥
section("3. 生成读写 API 密钥")
code, text = call("POST", "/api/me/tokens", {"name": "e2e-wavelog", "rights": "rw"}, jwt, expect=200)
key = jget(text)["data"]["token"]
print("  密钥 = %s…（%d 位）" % (key[:8], len(key)))

# ---------------------------------------------------------------- 4. v1 基础
section("4. v1：版本 / 鉴权 / 台站")
code, text = call("POST", "/index.php/api/version", {"key": key}, expect=200)
v = jget(text)
print("  version=%s rights=%s" % (v.get("version"), v.get("rights")))

code, text = call("POST", "/index.php/api/version", {"key": "wl_bogus_key"}, expect=401)
print("  无效密钥 reason=%s" % jget(text).get("reason"))

code, text = call("GET", "/index.php/api/station_info/%s" % key, expect=200)
stations = jget(text)
assert isinstance(stations, list), "station_info 必须返回裸数组"
print("  台站 %d 个" % len(stations))
for s in stations[:3]:
    print("    #%s %s %s %s" % (s["station_id"], s["station_callsign"],
                                s["station_profile_name"], s.get("station_flag")))
if not stations:
    print("  ! 没有台站，后续导入无法进行 —— 请先在网页端建台站")
    sys.exit(1)
sid = stations[0]["station_id"]

# ---------------------------------------------------------------- 5. v1 导入
section("5. v1：POST /qso 导入")
adif = ("<CALL:6>JA1ABC <QSO_DATE:8>20261022 <TIME_ON:6>052500 <BAND:3>20m "
        "<MODE:3>FT8 <RST_SENT:3>-05 <RST_RCVD:3>-12 <GRID:6>PM95VR <EOR>")
code, text = call("POST", "/index.php/api/qso",
                  {"key": key, "station_profile_id": str(sid), "type": "adif", "string": adif},
                  expect=201)
imp = jget(text)
print("  status=%s adif_count=%s adif_errors=%s" % (imp.get("status"), imp.get("adif_count"), imp.get("adif_errors")))
assert imp.get("string") == "", "string 必须回显空串"
assert imp.get("status") == "created", "导入状态不是 created"

code, text = call("POST", "/index.php/api/qso",
                  {"key": key, "station_profile_id": str(sid), "type": "adif", "string": adif},
                  expect=201)
print("  重复导入 adif_count=%s（幂等跳过）" % jget(text).get("adif_count"))

# ---------------------------------------------------------------- 6. v1 导出
section("6. v1：表单编码（curl --data-urlencode / PHP 网关的常见姿势）")
code, text = call_form("/index.php/api/version", [("key", key)], expect=200)
print("  表单鉴权 status=%s" % jget(text).get("status"))

# 同一条 ADIF 再传一次，重复会被跳过，不会污染数据
code, text = call_form("/index.php/api/qso",
                       [("key", key), ("station_profile_id", str(sid)),
                        ("type", "adif"), ("string", adif)], expect=201)
fi = jget(text)
print("  表单导入 status=%s adif_count=%s" % (fi.get("status"), fi.get("adif_count")))
assert fi.get("status") == "created", "表单提交也要能导入"

code, text = call_form("/index.php/api/get_contacts_adif",
                       [("key", key), ("station_id[]", str(sid)), ("fetchfromid", "0"),
                        ("limit", "50")], expect=200)
fe = jget(text)
print("  station_id[] 数组写法：%s 导出 %s 条" % (fe.get("message"), fe.get("exported_qsos")))
assert fe.get("status") == "successful", "PHP 数组写法必须能用"

code, text = call_form("/index.php/api/lookup", [("key", key), ("callsign", "JA1ABC")], expect=200)
print("  表单 lookup: dxcc=%s id=%s" % (jget(text).get("dxcc"), jget(text).get("dxcc_id")))

# ---------------------------------------------------------------- 7. v1 导出
section("7. v1：get_contacts_adif 增量导出")
code, text = call("POST", "/index.php/api/get_contacts_adif",
                  {"key": key, "station_id": sid, "fetchfromid": 0, "limit": 50}, expect=200)
ex = jget(text)
print("  %s 导出 %s 条，lastfetchedid=%s" % (ex.get("message"), ex.get("exported_qsos"), ex.get("lastfetchedid")))
assert ex.get("status") == "successful"
adif_out = ex.get("adif") or ""
assert "JA1ABC" in adif_out, "导出的 ADIF 里没有刚导入的呼号"
print("  ADIF 片段：%s" % adif_out.replace("\n", " ")[:110])

last_id = ex["lastfetchedid"]
code, text = call("POST", "/index.php/api/get_contacts_adif",
                  {"key": key, "station_id": sid, "fetchfromid": last_id, "limit": 50}, expect=200)
tail = jget(text)
print("  游标续拉：exported_qsos=%s adif=%r" % (tail.get("exported_qsos"), tail.get("adif")))

code, text = call("POST", "/index.php/api/get_contacts_adif",
                  {"key": key, "station_id": sid, "fetchfromid": 0, "limit": 50,
                   "output_format": "json", "fields": ["CALL", "BAND", "MODE", "QSO_DATE"]},
                  expect=200)
js = jget(text)
print("  JSON 导出 %s 条，首条=%s" % (js.get("exported_records"),
                                     json.dumps(js["qsos"][0], ensure_ascii=False) if js.get("qsos") else "无"))

# ---------------------------------------------------------------- 8. v1 统计 / 查重
section("8. v1：统计 / 呼号查重 / lookup / radio")
code, text = call("GET", "/index.php/api/statistics/%s" % key, expect=201)
st = jget(text)
print("  Today=%s total_qsos=%s month_qsos=%s year_qsos=%s"
      % (st.get("Today"), st.get("total_qsos"), st.get("month_qsos"), st.get("year_qsos")))

code, text = call("POST", "/index.php/api/lookup", {"key": key, "callsign": "JA1ABC"}, expect=200)
lk = jget(text)
print("  lookup: dxcc=%s id=%s cqz=%s flag=%s" % (lk.get("dxcc"), lk.get("dxcc_id"), lk.get("dxcc_cqz"), lk.get("dxcc_flag")))

code, text = call("POST", "/index.php/api/lookup", {"key": key, "callsign": "BG5IOW"}, expect=200)
cn = jget(text)
print("  lookup 中国: %s id=%s state=%s flag=%s（应为 China/318/江西省/五星红旗）"
      % (cn.get("dxcc"), cn.get("dxcc_id"), cn.get("state"), cn.get("dxcc_flag")))

code, text = call("POST", "/index.php/api/radio", {"key": key, "radio": "ft817"}, expect=200)
print("  radio 心跳=%s" % jget(text).get("status"))

# ---------------------------------------------------------------- 9. v2
section("9. v2：status / 列表 / 详情 / 删除")
code, text = call("GET", "/api/v2/status", expect=200)
print("  v2 status=%s name=%s" % (jget(text)["data"]["status"], jget(text)["data"]["name"]))

code, text = call("GET", "/api/v2/qso?per_page=3", token=key, expect=200)
page = jget(text)
print("  v2 列表 count=%s total=%s has_more=%s" % (page["meta"]["count"], page["meta"]["total"], page["meta"]["has_more"]))
first = page["data"][0] if page["data"] else None
if first:
    print("  首条 id=%s call=%s band=%s state=%s" % (first["id"], first["call"], first["band"], first["state"]))

code, text = call("GET", "/api/v2/qso/99999999", token=key, expect=404)
print("  不存在 id: %s" % jget(text)["error"]["code"])

code, text = call("GET", "/api/v2/qso", expect=401)
print("  无令牌: %s" % jget(text)["error"]["code"])

# 未实现的方法必须是真 405，不能是 200 + code:500（客户端会当成"改成功了"）
code, text = call("PUT", "/api/v2/qso/%s" % (first["id"] if first else 1), {}, token=key, expect=405)
print("  PUT -> 405 error.code=%s" % jget(text)["error"]["code"])

code, text = call("PUT", "/index.php/api/qso", {"key": key}, expect=405)
print("  v1 PUT -> 405 status=%s" % jget(text).get("status"))

# 清理：删掉刚才那条测试记录
ids = [q["id"] for q in page["data"] if q["call"] == "JA1ABC"]
if ids:
    call("DELETE", "/api/v2/qso/%d" % ids[0], token=key, expect=200)
    print("  已删除测试记录 id=%d" % ids[0])

# ---------------------------------------------------------------- 10. 收尾
section("10. 清理密钥")
call("DELETE", "/api/me/tokens/%d" % 0, jwt, expect=400) if False else None
code, text = call("GET", "/api/me/tokens", token=jwt, expect=200)
for t in jget(text)["data"]:
    if t.get("name") == "e2e-wavelog":
        call("DELETE", "/api/me/tokens/%s" % t["id"], token=jwt, expect=200)
        print("  已撤销测试密钥 id=%s" % t["id"])

print("\n================ 结果：%d 通过 / %d 失败 ================" % (ok_count, fail_count))
sys.exit(1 if fail_count else 0)
