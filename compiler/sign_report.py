"""Generate or verify detached ECDSA P-256 signatures (`report.json.sig`) for NullRoute lists.

Matches `ReportSignatureVerifier.kt` (`SHA256withECDSA`, Base64-encoded DER signature over raw bytes).

Usage:
  python sign_report.py sign   --key priv.pem --report ../dist/report.json
  python sign_report.py verify --pub pub.pem  --report ../dist/report.json --sig ../dist/report.json.sig
  python sign_report.py keygen --out-dir ./keys
"""
from __future__ import annotations

import argparse
import base64
import os
import sys

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec


def keygen(out_dir: str) -> None:
    os.makedirs(out_dir, exist_ok=True)
    priv = ec.generate_private_key(ec.SECP256R1())
    priv_pem = priv.private_bytes(
        serialization.Encoding.PEM,
        serialization.PrivateFormat.PKCS8,
        serialization.NoEncryption(),
    )
    pub_pem = priv.public_key().public_bytes(
        serialization.Encoding.PEM,
        serialization.PublicFormat.SubjectPublicKeyInfo,
    )
    priv_path = os.path.join(out_dir, "lists_signing_private.pem")
    pub_path = os.path.join(out_dir, "lists_signing_public.pem")
    with open(priv_path, "wb") as f:
        f.write(priv_pem)
    with open(pub_path, "wb") as f:
        f.write(pub_pem)
    print(f"Wrote private key (store in GitHub secret LISTS_SIGNING_PRIVATE_KEY_PEM): {priv_path}")
    print(f"Wrote public key (pass as -PlistsSigningPubKeyPem): {pub_path}")


def sign_report(key_path: str, report_path: str, sig_path: str) -> None:
    with open(key_path, "rb") as f:
        priv = serialization.load_pem_private_key(f.read(), password=None)
    with open(report_path, "rb") as f:
        data = f.read()
    sig = priv.sign(data, ec.ECDSA(hashes.SHA256()))
    with open(sig_path, "w", encoding="ascii") as f:
        f.write(base64.b64encode(sig).decode("ascii"))
    print(f"Signed {report_path} -> {sig_path}")


def verify_report(pub_path: str, report_path: str, sig_path: str) -> None:
    with open(pub_path, "rb") as f:
        pub = serialization.load_pem_public_key(f.read())
    with open(report_path, "rb") as f:
        data = f.read()
    with open(sig_path, "r", encoding="ascii") as f:
        sig = base64.b64decode(f.read().strip(), validate=True)
    pub.verify(sig, data, ec.ECDSA(hashes.SHA256()))
    print(f"Verified {report_path} against {sig_path}")


def main() -> int:
    p = argparse.ArgumentParser()
    sub = p.add_subparsers(dest="cmd", required=True)

    kg = sub.add_parser("keygen")
    kg.add_argument("--out-dir", required=True)

    sp = sub.add_parser("sign")
    sp.add_argument("--key", required=True)
    sp.add_argument("--report", required=True)
    sp.add_argument("--out", default=None)

    vp = sub.add_parser("verify")
    vp.add_argument("--pub", required=True)
    vp.add_argument("--report", required=True)
    vp.add_argument("--sig", required=True)

    args = p.parse_args()
    if args.cmd == "keygen":
        keygen(args.out_dir)
    elif args.cmd == "sign":
        sign_report(args.key, args.report, args.out or f"{args.report}.sig")
    elif args.cmd == "verify":
        verify_report(args.pub, args.report, args.sig)
    return 0


if __name__ == "__main__":
    sys.exit(main())
