#!/usr/bin/env python3
"""Sign the built APK with the app's own key, kept only as the SIGN_SEED secret.

The key is made the same way from the same SIGN_SEED every time (an EC P-256 key and a
self-signed certificate with fixed dates, signed deterministically), so every build has the
same signer. A signing lineage from the old public Telegram test key to this key lets the
new APK install over versions signed the old way (Android 9+ keeps the user's data).
Without SIGN_SEED nothing changes: the APK stays signed the old way.
Usage: sign_rotate.py APK
"""
import datetime, glob, hashlib, os, secrets, subprocess, sys, tempfile

apk = sys.argv[1]
seed = os.environ.get("SIGN_SEED", "").strip()
if len(seed) < 20:
    print("::warning::SIGN_SEED is not set (or shorter than 20 characters): the APK keeps the old signature.")
    sys.exit(0)

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.serialization import pkcs12
from cryptography.x509.oid import NameOID

N = int("FFFFFFFF00000000FFFFFFFFFFFFFFFFBCE6FAADA7179E84F3B9CAC2FC632551", 16)
d = int.from_bytes(hashlib.sha512(b"currency-apk-sign|" + seed.encode()).digest(), "big") % (N - 1) + 1
key = ec.derive_private_key(d, ec.SECP256R1())
name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "Currency")])
utc = datetime.timezone.utc
cert = (x509.CertificateBuilder().subject_name(name).issuer_name(name).public_key(key.public_key())
        .serial_number(1).not_valid_before(datetime.datetime(2026, 12, 1, tzinfo=utc))
        .not_valid_after(datetime.datetime(2126, 12, 1, tzinfo=utc))
        .sign(key, hashes.SHA256(), ecdsa_deterministic=True))
print("new signer certificate SHA-256:", hashlib.sha256(cert.public_bytes(serialization.Encoding.DER)).hexdigest())

tools = sorted(glob.glob(os.path.join(os.environ["ANDROID_HOME"], "build-tools", "*", "apksigner")))
apksigner = tools[-1]
work = tempfile.mkdtemp()
pw = secrets.token_hex(16)
new_ks = os.path.join(work, "new.p12")
with open(new_ks, "wb") as f:
    f.write(pkcs12.serialize_key_and_certificates(b"currency", key, cert, None, serialization.BestAvailableEncryption(pw.encode())))
old = ["--ks", "TMessagesProj/config/release.keystore", "--ks-pass", "pass:android", "--ks-key-alias", "androidkey", "--key-pass", "pass:android"]
new = ["--ks", new_ks, "--ks-type", "PKCS12", "--ks-pass", "pass:" + pw, "--ks-key-alias", "currency", "--key-pass", "pass:" + pw]
lineage = os.path.join(work, "lineage")
out = os.path.join(work, "signed.apk")
try:
    subprocess.check_call([apksigner, "rotate", "--out", lineage, "--old-signer"] + old + ["--new-signer"] + new)
    subprocess.check_call([apksigner, "sign"] + old + ["--next-signer"] + new + ["--lineage", lineage, "--out", out, apk])
    v = subprocess.check_output([apksigner, "verify", "-v", "--print-certs", out], text=True)
    if "Verified using v3 scheme (APK Signature Scheme v3): true" not in v and "v3.1 scheme" not in v:
        print(v)
        sys.exit("the new APK has no v3 signature")
    print("\n".join(l for l in v.splitlines() if "Verified" in l or "Signer" in l and "SHA-256" in l))
    os.replace(out, apk)
finally:
    for f in (new_ks, lineage):
        if os.path.exists(f):
            os.remove(f)
print("signed with the app's own key")
