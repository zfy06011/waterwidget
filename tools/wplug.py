"""Create an Ed25519 publisher key or sign a WaterWidget plugin directory."""

import argparse
import base64
import hashlib
import json
from pathlib import Path
import zipfile

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey


def fingerprint(key):
    public = key.public_key().public_bytes(
        serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo
    )
    return base64.b64encode(public).decode("ascii"), hashlib.sha256(public).hexdigest()


def load_key(path):
    key = serialization.load_pem_private_key(path.read_bytes(), password=None)
    if not isinstance(key, Ed25519PrivateKey):
        raise ValueError("Expected an Ed25519 PKCS#8 key")
    return key


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    keygen = commands.add_parser("keygen")
    keygen.add_argument("key", type=Path)
    info = commands.add_parser("fingerprint")
    info.add_argument("key", type=Path)
    pack = commands.add_parser("pack")
    pack.add_argument("source", type=Path)
    pack.add_argument("key", type=Path)
    pack.add_argument("output", type=Path)
    args = parser.parse_args()
    if args.command == "keygen":
        key = Ed25519PrivateKey.generate()
        with args.key.open("xb") as out:
            out.write(key.private_bytes(
                serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption()
            ))
        print(fingerprint(key)[1])
        return

    key = load_key(args.key)
    public, digest = fingerprint(key)
    if args.command == "fingerprint":
        print(digest)
        return
    script = (args.source / "entry.js").read_bytes()
    script.decode("utf-8")
    if not 1 <= len(script) <= 128 * 1024:
        raise ValueError("entry.js must be between 1 byte and 128 KiB")
    manifest = json.loads((args.source / "plugin.json").read_text(encoding="utf-8"))
    manifest.update(signerPublicKey=public, entrySha256=hashlib.sha256(script).hexdigest())
    data = json.dumps(manifest, ensure_ascii=False, separators=(",", ":")).encode()
    if len(data) > 24 * 1024:
        raise ValueError("plugin.json exceeds 24 KiB")
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(args.output, "w", compression=zipfile.ZIP_DEFLATED) as archive:
        archive.writestr("plugin.json", data)
        archive.writestr("entry.js", script)
        archive.writestr("signature.ed25519", key.sign(data))
    print(digest)


if __name__ == "__main__":
    main()
