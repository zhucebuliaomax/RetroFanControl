#!/usr/bin/env python3
"""Build and v2-sign RP6 icon mask RRO overlay APKs into app assets."""

import hashlib
import os
import shutil
import struct
import subprocess
import sys
import tempfile
from pathlib import Path

APK_SIG_BLOCK_MAGIC = b"APK Sig Block 42"
APK_SIGNATURE_SCHEME_V2_BLOCK_ID = 0x7109871A
SIG_ALG_RSA_PKCS1_V1_5_WITH_SHA256 = 0x0103
CHUNK_SIZE = 1024 * 1024

SHAPE_OVERLAYS = [
    (
        "RP6IconMaskSquareOverlay",
        "org.rp6.overlay.iconmask.square",
        "M50,0L100,0 100,100 0,100 0,0z",
    ),
    (
        "RP6IconMaskRoundedRectOverlay",
        "org.rp6.overlay.iconmask.roundedrect",
        "M50,0L88,0 C94.4,0 100,5.4 100 12 L100,88 C100,94.6 94.6,100 88 100 L12,100 C5.4,100 0,94.6 0,88 L0 12 C0 5.4 5.4 0 12 0 L50,0 Z",
    ),
    (
        "RP6IconMaskRoundedSquareOverlay",
        "org.rp6.overlay.iconmask.roundedsquare",
        "M22,0 L78,0 C90.15,0 100,9.85 100,22 L100,78 C100,90.15 90.15,100 78,100 L22,100 C9.85,100 0,90.15 0,78 L0,22 C0,9.85 9.85,0 22,0 Z",
    ),
    (
        "RP6IconMaskSquircleOverlay",
        "org.rp6.overlay.iconmask.squircle",
        "M50,0 C10,0 0,10 0,50 0,90 10,100 50,100 90,100 100,90 100,50 100,10 90,0 50,0 Z",
    ),
    (
        "RP6IconMaskTeardropOverlay",
        "org.rp6.overlay.iconmask.teardrop",
        "M50,0 A50,50,0,0,1,100,50 L100,85 A15,15,0,0,1,85,100 L50,100 A50,50,0,0,1,50,0 Z",
    ),
    (
        "RP6IconMaskPebbleOverlay",
        "org.rp6.overlay.iconmask.pebble",
        "M55,0 C82.5,0 100,17.5 100,45 C100,79.5 79.5,100 45,100 C17.5,100 0,82.5 0,55 C0,20.5 20.5,0 55,0 Z",
    ),
    (
        "RP6IconMaskArchOverlay",
        "org.rp6.overlay.iconmask.arch",
        "M0,50 A50,50,0,0,1,100,50 L100,84 A16,16,0,0,1,84,100 L16,100 A16,16,0,0,1,0,84 Z",
    ),
    (
        "RP6IconMaskHexagonOverlay",
        "org.rp6.overlay.iconmask.hexagon",
        "M43.07,4 Q50,0 56.93,4 L86.37,21 Q93.3,25 93.3,33 L93.3,67 Q93.3,75 86.37,79 L56.93,96 Q50,100 43.07,96 L13.63,79 Q6.7,75 6.7,67 L6.7,33 Q6.7,25 13.63,21 Z",
    ),
    (
        "RP6IconMaskCloverOverlay",
        "org.rp6.overlay.iconmask.clover",
        "M50,9 A29,29,0,1,1,91,50 A29,29,0,1,1,50,91 A29,29,0,1,1,9,50 A29,29,0,1,1,50,9 Z",
    ),
]


def find_android_sdk() -> Path:
    candidates = [
        os.environ.get("ANDROID_HOME"),
        os.environ.get("ANDROID_SDK_ROOT"),
        str(Path.home() / "Library/Android/sdk"),
        "/usr/local/lib/android/sdk",
        str(Path.home() / "Android/Sdk"),
    ]
    for raw in candidates:
        if not raw:
            continue
        path = Path(raw)
        if (path / "build-tools").is_dir() and (path / "platforms").is_dir():
            return path
    raise RuntimeError("Android SDK not found (set ANDROID_HOME or ANDROID_SDK_ROOT)")


def version_key(path: Path) -> tuple:
    parts = []
    for token in path.name.replace("android-", "").replace("-", ".").split("."):
        parts.append((0, int(token)) if token.isdigit() else (1, token))
    return tuple(parts)


def find_eocd(data: bytes) -> int:
    min_pos = max(0, len(data) - 65535 - 22)
    for pos in range(len(data) - 22, min_pos - 1, -1):
        if data[pos : pos + 4] == b"PK\x05\x06":
            comment_len = struct.unpack_from("<H", data, pos + 20)[0]
            if pos + 22 + comment_len == len(data):
                return pos
    raise ValueError("ZIP End of Central Directory not found")


def lp(blob: bytes) -> bytes:
    return struct.pack("<I", len(blob)) + blob


def chunk_digests(buf: bytes) -> list[bytes]:
    out = []
    for off in range(0, len(buf), CHUNK_SIZE):
        chunk = buf[off : off + CHUNK_SIZE]
        h = hashlib.sha256()
        h.update(b"\xa5")
        h.update(struct.pack("<I", len(chunk)))
        h.update(chunk)
        out.append(h.digest())
    return out


def compute_content_digest(zip_entries: bytes, central_dir: bytes, eocd_for_digest: bytes) -> bytes:
    chunks = []
    chunks.extend(chunk_digests(zip_entries))
    chunks.extend(chunk_digests(central_dir))
    chunks.extend(chunk_digests(eocd_for_digest))
    h = hashlib.sha256()
    h.update(b"\x5a")
    h.update(struct.pack("<I", len(chunks)))
    for chunk in chunks:
        h.update(chunk)
    return h.digest()


def sign_apk_v2(in_apk: Path, out_apk: Path, key_pem: Path, cert_der: bytes, pub_der: bytes) -> None:
    data = in_apk.read_bytes()
    eocd_off = find_eocd(data)
    cd_size, cd_off = struct.unpack_from("<II", data, eocd_off + 12)
    if cd_off + cd_size != eocd_off:
        raise ValueError("Central directory does not immediately precede EOCD")

    zip_entries = data[:cd_off]
    central_dir = data[cd_off:eocd_off]
    eocd = bytearray(data[eocd_off:])
    content_digest = compute_content_digest(zip_entries, central_dir, bytes(eocd))

    digest_entry = lp(struct.pack("<I", SIG_ALG_RSA_PKCS1_V1_5_WITH_SHA256) + lp(content_digest))
    signed_data = lp(digest_entry) + lp(lp(cert_der)) + lp(b"")

    with tempfile.NamedTemporaryFile(delete=False) as tmp:
        tmp.write(signed_data)
        tmp_path = tmp.name
    try:
        sig_bytes = subprocess.check_output(
            ["openssl", "dgst", "-sha256", "-sign", str(key_pem), tmp_path]
        )
    finally:
        os.unlink(tmp_path)

    signature_entry = lp(struct.pack("<I", SIG_ALG_RSA_PKCS1_V1_5_WITH_SHA256) + lp(sig_bytes))
    signer = lp(signed_data) + lp(signature_entry) + lp(pub_der)
    signers = lp(lp(signer))
    v2_pair = struct.pack("<QI", 4 + len(signers), APK_SIGNATURE_SCHEME_V2_BLOCK_ID) + signers
    block_size_field = len(v2_pair) + 8 + 16
    sig_block = (
        struct.pack("<Q", block_size_field)
        + v2_pair
        + struct.pack("<Q", block_size_field)
        + APK_SIG_BLOCK_MAGIC
    )

    struct.pack_into("<I", eocd, 16, cd_off + len(sig_block))
    out_apk.write_bytes(zip_entries + sig_block + central_dir + eocd)


def build_one(
    name: str,
    manifest_xml: str,
    config_xml: str,
    aapt2: Path,
    zipalign: Path,
    android_jar: Path,
    key_pem: Path,
    cert_der: bytes,
    pub_der: bytes,
    work_root: Path,
    out_dir: Path,
) -> Path:
    ov_dir = work_root / name
    res_values = ov_dir / "res" / "values"
    res_values.mkdir(parents=True, exist_ok=True)
    manifest = ov_dir / "AndroidManifest.xml"
    manifest.write_text(manifest_xml, encoding="utf-8")
    (res_values / "config.xml").write_text(config_xml, encoding="utf-8")

    res_zip = ov_dir / "res.zip"
    unsigned = ov_dir / "unsigned.apk"
    aligned = ov_dir / "aligned.apk"
    out_apk = out_dir / f"{name}.apk"

    subprocess.run([str(aapt2), "compile", "--dir", str(ov_dir / "res"), "-o", str(res_zip)], check=True)
    subprocess.run(
        [
            str(aapt2),
            "link",
            "-I",
            str(android_jar),
            "--manifest",
            str(manifest),
            "--min-sdk-version",
            "33",
            "--target-sdk-version",
            "37",
            "-o",
            str(unsigned),
            str(res_zip),
        ],
        check=True,
    )
    subprocess.run([str(zipalign), "-f", "-p", "4", str(unsigned), str(aligned)], check=True)
    sign_apk_v2(aligned, out_apk, key_pem, cert_der, pub_der)
    return out_apk


def main() -> None:
    repo_root = Path(__file__).resolve().parent.parent
    out_dir = repo_root / "app" / "src" / "main" / "assets" / "rp6_tweaks" / "overlays"
    out_dir.mkdir(parents=True, exist_ok=True)
    for existing in out_dir.glob("*.apk"):
        existing.unlink()

    sdk = find_android_sdk()
    bt_dirs = sorted(
        [d for d in (sdk / "build-tools").iterdir() if (d / "aapt2").is_file() and (d / "zipalign").is_file()],
        key=version_key,
    )
    if not bt_dirs:
        raise RuntimeError(f"aapt2/zipalign not found under {sdk / 'build-tools'}")
    bt_dir = bt_dirs[-1]
    aapt2 = bt_dir / "aapt2"
    zipalign = bt_dir / "zipalign"
    apksigner = bt_dir / "apksigner"

    platform_dirs = sorted(
        [d for d in (sdk / "platforms").iterdir() if (d / "android.jar").is_file()],
        key=version_key,
    )
    if not platform_dirs:
        raise RuntimeError(f"android.jar not found under {sdk / 'platforms'}")
    android_jar = platform_dirs[-1] / "android.jar"

    with tempfile.TemporaryDirectory() as tmp:
        work_root = Path(tmp)
        key_pem = work_root / "overlay.key.pem"
        cert_der_path = work_root / "overlay.cert.der"

        subprocess.run(["openssl", "genrsa", "-out", str(key_pem), "2048"], check=True, stderr=subprocess.DEVNULL)
        subprocess.run(
            [
                "openssl",
                "req",
                "-new",
                "-x509",
                "-key",
                str(key_pem),
                "-out",
                str(cert_der_path),
                "-outform",
                "DER",
                "-days",
                "10000",
                "-subj",
                "/CN=RetroControl RP6 Tweaks Overlay",
            ],
            check=True,
            stderr=subprocess.DEVNULL,
        )
        cert_der = cert_der_path.read_bytes()
        pub_der = subprocess.check_output(["openssl", "pkey", "-in", str(key_pem), "-pubout", "-outform", "DER"])

        built: list[Path] = []
        built.append(
            build_one(
                name="RP6IconNoRoundOverlay",
                manifest_xml="""<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="org.rp6.overlay.icon.noround"
    android:versionCode="1"
    android:versionName="1.0">
    <application android:hasCode="false" />
    <overlay
        android:targetPackage="android"
        android:isStatic="false"
        android:priority="800" />
</manifest>
""",
                config_xml="""<?xml version="1.0" encoding="utf-8"?>
<resources>
    <bool name="config_useRoundIcon">false</bool>
</resources>
""",
                aapt2=aapt2,
                zipalign=zipalign,
                android_jar=android_jar,
                key_pem=key_pem,
                cert_der=cert_der,
                pub_der=pub_der,
                work_root=work_root,
                out_dir=out_dir,
            )
        )

        for name, package, path_data in SHAPE_OVERLAYS:
            built.append(
                build_one(
                    name=name,
                    manifest_xml=f"""<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="{package}"
    android:versionCode="1"
    android:versionName="1.0">
    <application android:hasCode="false" />
    <overlay
        android:targetPackage="android"
        android:category="org.rp6.iconmask"
        android:isStatic="false"
        android:priority="900" />
</manifest>
""",
                    config_xml=f"""<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="config_icon_mask" translatable="false">{path_data}</string>
</resources>
""",
                    aapt2=aapt2,
                    zipalign=zipalign,
                    android_jar=android_jar,
                    key_pem=key_pem,
                    cert_der=cert_der,
                    pub_der=pub_der,
                    work_root=work_root,
                    out_dir=out_dir,
                )
            )

        for apk in built:
            if apksigner.is_file():
                subprocess.run([str(apksigner), "verify", "--min-sdk-version", "33", str(apk)], check=True)
            print(f"Built & verified: {apk.name} ({apk.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
