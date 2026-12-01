#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
LoTW 端到端验证（离线可跑，不会真的向 ARRL 上传）

覆盖：
  1. 导入 .p12 证书 → 解析呼号 / DXCC / 有效期
  2. 状态接口返回待上传数量
  3. 导出 tQ8 → 结构校验（gzip / tCERT / tSTATION / tCONTACT）
  4. 用证书公钥验证签名 —— 这是最关键的一步：
     只要字段顺序、编码、大小写任何一处与 TQSL 不一致，验签必然失败
  5. 未配置账号时下载接口给出明确错误

用法：
  python tools/lotw_check.py --base http://localhost:8088 \
      --p12 D:/tmp/lotwtest/test.p12 --password test123456
"""
import argparse
import base64
import gzip
import io
import json
import os
import re
import subprocess
import sys
import tempfile
import urllib.error
import urllib.request
import uuid

PASSED, FAILED = [], []


def opener():
    return urllib.request.build_opener(urllib.request.ProxyHandler({}))


OPENER = opener()


def call(base, method, path, body=None, token=None, raw=False, form=None):
    url = base.rstrip("/") + path
    headers = {"Accept": "*/*"}
    data = None
    if form is not None:
        boundary = "----check" + uuid.uuid4().hex
        buf = io.BytesIO()
        for k, v in form.items():
            buf.write(("--%s\r\n" % boundary).encode())
            buf.write(('Content-Disposition: form-data; name="%s"\r\n\r\n' % k).encode())
            buf.write(str(v).encode("utf-8"))
            buf.write(b"\r\n")
        buf.write(("--%s--\r\n" % boundary).encode())
        data = buf.getvalue()
        headers["Content-Type"] = "multipart/form-data; boundary=" + boundary
    elif body is not None:
        data = json.dumps(body, ensure_ascii=False).encode()
        headers["Content-Type"] = "application/json; charset=utf-8"
    if token:
        headers["Authorization"] = "Bearer " + token
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with OPENER.open(req, timeout=60) as r:
            payload = r.read()
            status = r.status
    except urllib.error.HTTPError as e:
        payload = e.read()
        status = e.code
    if raw:
        return status, payload
    try:
        return status, json.loads(payload.decode("utf-8", "replace"))
    except Exception:
        return status, payload.decode("utf-8", "replace")


def check(name, cond, detail=""):
    if cond:
        PASSED.append(name)
        print("  [PASS] %s" % name)
    else:
        FAILED.append(name)
        print("  [FAIL] %s  %s" % (name, detail))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", default="http://localhost:8088")
    ap.add_argument("--user", default="admin")
    ap.add_argument("--password", default=os.environ.get("GBQLOG_PASSWORD", ""),
                    help="管理员密码；不提供默认值，可用 GBQLOG_PASSWORD 环境变量")
    ap.add_argument("--p12", required=True)
    ap.add_argument("--p12-password", default="")
    ap.add_argument("--logbook", type=int, default=1)
    args = ap.parse_args()
    base = args.base

    print("=== LoTW 端到端验证 @ %s" % base)

    print("\n[1] 登录")
    st, res = call(base, "POST", "/api/auth/login",
                   {"username": args.user, "password": args.password, "encrypted": False})
    check("管理员登录", st == 200 and res.get("code") == 200, str(res)[:200])
    tok = res["data"]["accessToken"]

    # 清掉旧证书，保证可重复执行
    st, certs = call(base, "GET", "/api/lotw/certs", token=tok)
    for c in (certs.get("data") or []):
        call(base, "DELETE", "/api/lotw/certs/%s" % c["id"], token=tok)

    print("\n[2] 导入 .p12 证书")
    with open(args.p12, "rb") as f:
        content = f.read()
    boundary = "----check" + uuid.uuid4().hex
    body = io.BytesIO()
    body.write(("--%s\r\n" % boundary).encode())
    body.write(b'Content-Disposition: form-data; name="file"; filename="test.p12"\r\n')
    body.write(b"Content-Type: application/octet-stream\r\n\r\n")
    body.write(content)
    body.write(b"\r\n")
    if args.p12_password:
        body.write(("--%s\r\n" % boundary).encode())
        body.write(b'Content-Disposition: form-data; name="password"\r\n\r\n')
        body.write(args.p12_password.encode())
        body.write(b"\r\n")
    body.write(("--%s--\r\n" % boundary).encode())

    req = urllib.request.Request(base + "/api/lotw/certs", data=body.getvalue(),
                                 headers={"Content-Type": "multipart/form-data; boundary=" + boundary,
                                          "Authorization": "Bearer " + tok}, method="POST")
    with OPENER.open(req, timeout=60) as r:
        res = json.loads(r.read())
    check("证书导入成功", res.get("code") == 200, str(res)[:300])
    cert = res.get("data", {})
    check("解析出呼号", cert.get("callsign") == "N0CALL", str(cert.get("callsign")))
    check("解析出 DXCC=318", cert.get("dxcc") == 318, str(cert.get("dxcc")))
    check("解析出有效期", bool(cert.get("dateExpires")), str(cert.get("dateExpires")))
    check("未过期", cert.get("expired") is False, str(cert.get("expired")))

    print("\n[3] 同步状态")
    st, sres = call(base, "GET", "/api/lotw/status?logbookId=%d" % args.logbook, token=tok)
    status = sres.get("data", {})
    check("状态接口可用", st == 200 and "pending" in status, str(sres)[:200])
    check("存在待上传记录", (status.get("pending") or 0) > 0, str(status.get("pending")))
    print("    待上传=%s 已上传=%s 已确认=%s" % (status.get("pending"), status.get("sent"), status.get("confirmed")))

    print("\n[4] 导出 tQ8 并校验结构")
    st, blob = call(base, "GET", "/api/lotw/tq8?logbookId=%d" % args.logbook, token=tok, raw=True)
    check("tQ8 下载成功", st == 200 and len(blob) > 100, "http=%s len=%s" % (st, len(blob)))
    check("是 gzip 格式", blob[:2] == b"\x1f\x8b", str(blob[:4]))
    adif = gzip.decompress(blob).decode("utf-8")
    check("含 TQSL 标识行", adif.startswith("<TQSL_IDENT:54>TQSL"), adif[:40])
    check("含 tCERT 记录", "<Rec_Type:5>tCERT" in adif)
    check("含 tSTATION 记录", "<Rec_Type:8>tSTATION" in adif)
    check("含 tCONTACT 记录", "<Rec_Type:8>tCONTACT" in adif)
    check("台站呼号取自证书", "<CALL:6>N0CALL" in adif)
    check("含 DXCC 字段", "<DXCC:3>318" in adif)
    check("含签名标签", "<SIGN_LOTW_V2.0:" in adif)
    check("含 SIGNDATA", "<SIGNDATA:" in adif)

    print("\n[5] 用证书公钥验签（关键）")
    # 从 p12 导出证书再用 openssl 验签。别名不固定（TQSL 导出时通常是呼号），
    # 所以先用 keytool -list 取第一个别名，避免硬编码 "lotw" 在别人的证书上失败。
    tmp = tempfile.mkdtemp()
    pem = os.path.join(tmp, "cert.pem")
    jdk = os.environ.get("JAVA_HOME", r"D:/Java/jdk-21.0.11")
    keytool = os.path.join(jdk, "bin", "keytool.exe")
    storepass = args.p12_password or "changeit"
    lst = subprocess.run([keytool, "-list", "-keystore", args.p12, "-storepass", storepass],
                         capture_output=True)
    listing = (lst.stdout or b"").decode("utf-8", "replace")
    alias = "lotw"
    for line in listing.splitlines():
        if "," in line and "PrivateKeyEntry" in line:
            alias = line.split(",")[0].strip()
            break
    print("    · 证书别名：%s" % alias)
    subprocess.run([keytool, "-exportcert", "-rfc", "-alias", alias,
                    "-keystore", args.p12, "-storepass", storepass,
                    "-file", pem], check=True, capture_output=True)
    # OpenSSL 3.x 的 dgst -verify 不认证书文件，先单独抽出公钥
    pub = os.path.join(tmp, "pub.pem")
    with open(pub, "wb") as f:
        p = subprocess.run(["openssl", "x509", "-in", pem, "-pubkey", "-noout"],
                           capture_output=True)
        check("从证书导出公钥", p.returncode == 0, (p.stderr or b"").decode()[:200])
        f.write(p.stdout)

    ok_count = 0
    total = 0
    for m in re.finditer(r"<SIGN_LOTW_V2\.0:(\d+):6>", adif):
        total += 1
        length = int(m.group(1))
        block = adif[m.end(): m.end() + length]
        b64 = block.replace("\n", "")
        data_m = re.compile(r"<SIGNDATA:(\d+)>").search(adif, m.end())
        if not data_m:
            continue
        end = adif.find("<eor>", data_m.end())
        sign_str = adif[data_m.end(): end].rstrip("\n")
        # 用 openssl 验签
        sfile = os.path.join(tmp, "s.txt")
        sigfile = os.path.join(tmp, "s.sig")
        with open(sfile, "wb") as f:
            f.write(sign_str.encode())
        with open(sigfile, "wb") as f:
            f.write(base64.b64decode(b64))
        p = subprocess.run(["openssl", "dgst", "-sha1", "-verify", pub,
                            "-signature", sigfile, sfile], capture_output=True, text=True)
        if p.returncode == 0:
            ok_count += 1
        else:
            print("    验签失败：%s" % (p.stdout or p.stderr).strip())

    check("至少一条 tCONTACT 被校验", total > 0, "total=%d" % total)
    check("全部签名通过公钥验证", ok_count == total and total > 0,
          "ok=%d/%d" % (ok_count, total))

    print("\n[6] 未配置账号时的下载行为")
    st, ares = call(base, "GET", "/api/lotw/account", token=tok)
    if not (ares.get("data") or {}).get("configured"):
        st, dres = call(base, "POST", "/api/lotw/download?sinceDays=7", token=tok)
        check("未配置账号时给出明确提示",
              isinstance(dres, dict) and dres.get("code") == 400 and "账号" in str(dres.get("message")),
              str(dres)[:200])
    else:
        check("已配置账号，跳过该用例", True)

    print("\n=== 结果：%d 通过 / %d 失败" % (len(PASSED), len(FAILED)))
    return 1 if FAILED else 0


if __name__ == "__main__":
    sys.exit(main())
