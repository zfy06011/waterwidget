"""Pack a standalone Runtime V2 project with an existing Ed25519 key."""

import argparse
import hashlib
import json
import re
import zipfile
from pathlib import Path

from wplug import fingerprint, load_key


def encode(value):
    return json.dumps(value, ensure_ascii=False, sort_keys=True, separators=(",", ":")).encode()


def digest(data):
    return hashlib.sha256(data).hexdigest()


def collect(source):
    files = {}
    for root in ("ui", "runtime"):
        for path in sorted((source / root).rglob("*")):
            if path.is_symlink():
                raise ValueError("Symlinks are unsupported")
            if not path.is_file():
                continue
            name = path.relative_to(source).as_posix()
            if len(name) > 220 or not all(re.fullmatch(r"[A-Za-z0-9_-][A-Za-z0-9_.-]{0,79}", p) for p in name.split("/")):
                raise ValueError(f"Invalid file name: {name}")
            if root == "runtime" and name != "runtime/worker.js":
                raise ValueError("Bundle worker dependencies into runtime/worker.js")
            if root == "ui" and path.suffix not in {".html", ".js", ".css", ".png", ".jpg", ".jpeg", ".webp", ".woff2", ".json"}:
                raise ValueError(f"Unsupported asset: {name}")
            files[name] = path.read_bytes()
            limit = 128 * 1024 if root == "runtime" else 2 * 1024 * 1024
            if len(files[name]) > limit:
                raise ValueError(f"File exceeds limit: {name}")
    return files


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("key", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    source = args.source.resolve(strict=True)
    files = collect(source)
    if "ui/sdk.js" not in files:
        sdk = Path(__file__).resolve().parent.parent / "plugin-api" / "v2" / "client.js"
        files["ui/sdk.js"] = sdk.read_bytes()
    manifest = json.loads((source / "manifest.json").read_text(encoding="utf-8"))
    if manifest.get("schemaVersion") != 2 or manifest.get("hostApi") != 2:
        raise ValueError("Expected schemaVersion and hostApi 2")
    if manifest.get("ui") not in files or "runtime/worker.js" not in files:
        raise ValueError("HTML entry or Worker is missing")
    integrity = encode({name: digest(data) for name, data in files.items()})
    key = load_key(args.key)
    public, _ = fingerprint(key)
    manifest.update(signerPublicKey=public, integritySha256=digest(integrity))
    raw = encode(manifest)
    files.update({"manifest.json": raw, "integrity.json": integrity, "signature.ed25519": key.sign(raw)})
    if len(files) > 96 or sum(map(len, files.values())) > 8 * 1024 * 1024 or max(len(raw), len(integrity)) > 24 * 1024:
        raise ValueError("Package exceeds host limits")
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(args.output, "w", compression=zipfile.ZIP_DEFLATED) as archive:
        for name, data in sorted(files.items()):
            archive.writestr(name, data)


if __name__ == "__main__":
    main()
