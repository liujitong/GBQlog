#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
生成一张「长得像 LoTW 证书」的自签 .p12，仅用于本地验证证书解析 / tq8 签名链路。

真实 LoTW 证书由 TQSL 签发并在 ARRL 注册；这里生成的自签证书**不会被 ARRL 接受**，
上传后会在 ARRL 后台审核时被拒，因此只能用于：
  - 验证 /api/lotw/certs 能否解析呼号、DXCC、有效期；
  - 验证 /api/lotw/tq8 能否产出结构正确的 tq8（含 SIGN_LOTW_V / SIGNDATA）。

用法：
  pip install cryptography
  python gen_lotw_test_cert.py --callsign N0CALL --out N0CALL.p12 --password changeit

注意：
  JDK 对「完全无密码」的 p12 兼容性不好（KeyStore 能 load 但 aliases 为空），
  所以这里默认用 --password 保护；导入接口需要填同一个密码。
"""
import argparse
import datetime

from cryptography import x509
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.hazmat.primitives.serialization import (
    BestAvailableEncryption,
    NoEncryption,
    pkcs12,
)
from cryptography.x509.oid import NameOID, ObjectIdentifier

# LoTW 把呼号放在这个私有 OID 里；CN 是持证人姓名，不是呼号
LOTW_CALL_OID = ObjectIdentifier("1.3.6.1.4.1.12348.1.1")


def build(callsign, name, dxcc, password, days):
    key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    subject = x509.Name([
        x509.NameAttribute(LOTW_CALL_OID, callsign.upper()),
        x509.NameAttribute(NameOID.COMMON_NAME, name),
        x509.NameAttribute(NameOID.ORGANIZATION_NAME, "GBQlog test certificate"),
        x509.NameAttribute(NameOID.ORGANIZATIONAL_UNIT_NAME, str(dxcc)),
    ])
    now = datetime.datetime.now(datetime.timezone.utc)
    cert = (
        x509.CertificateBuilder()
        .subject_name(subject)
        .issuer_name(subject)
        .public_key(key.public_key())
        .serial_number(x509.random_serial_number())
        .not_valid_before(now - datetime.timedelta(days=1))
        .not_valid_after(now + datetime.timedelta(days=days))
        .sign(key, hashes.SHA256())
    )
    encryption = BestAvailableEncryption(password.encode()) if password else NoEncryption()
    return pkcs12.serialize_key_and_certificates(
        callsign.upper().encode(), key, cert, None, encryption)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--callsign", default="N0CALL")
    ap.add_argument("--name", default="Test Operator")
    ap.add_argument("--dxcc", type=int, default=318, help="中国=318")
    ap.add_argument("--password", default="changeit", help="p12 密码；导入接口要填同一个")
    ap.add_argument("--days", type=int, default=365)
    ap.add_argument("--out", default="N0CALL.p12")
    args = ap.parse_args()

    data = build(args.callsign, args.name, args.dxcc, args.password, args.days)
    with open(args.out, "wb") as f:
        f.write(data)
    print(f"已生成 {args.out}（{len(data)} 字节）")
    print(f"  呼号 {args.callsign.upper()} / DXCC {args.dxcc} / 密码 "
          f"{args.password or '<空>'}")
    print("  这是自签测试证书，ARRL 不会接受其上传；请勿用于真实日志。")


if __name__ == "__main__":
    main()