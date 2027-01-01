import argparse
import json
import os
from pathlib import Path
import re
import struct
import subprocess
import xml.etree.ElementTree as ET
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
APP_IDS = {"debug": "com.lumaplay.app.debug", "release": "com.lumaplay.app"}
NATIVE_MODULES = (
    "libavcodec.so", "libavutil.so", "libffmpeg_jni.so", "libswresample.so",
    "libijkffmpeg.so", "libijksdl.so", "libplayer.so", "librtmp-jni.so",
    "libquickjs-android-wrapper.so",
)


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def check_translations(res):
    """Match UI keys and their formatted arguments, including each English plural form."""
    for en in (res / "values-en").glob("*.xml"):
        # The older general strings.xml still contains untranslated legacy screens.
        if en.name == "strings.xml":
            continue
        def entries(path):
            result = {}
            for node in ET.parse(path).getroot():
                if node.tag not in ("string", "plurals") or node.get("translatable") == "false":
                    continue
                key = node.tag, node.attrib["name"]
                forms = list(node) if node.tag == "plurals" else [node]
                result[key] = {tuple(sorted(re.findall(r"%(?:\d+\$)?[dsf]", item.text or "")))
                               for item in forms}
            return result

        original = entries(res / "values" / en.name)
        translated = entries(en)
        mismatch = [key[1] for key in original.keys() | translated.keys()
                    if original.get(key) != translated.get(key)]
        require(not mismatch, f"Check bilingual resources in {en.name}: {sorted(mismatch)}")


def check_sources():
    files = subprocess.check_output(["git", "ls-files", "-z"]).decode().split("\0")
    for name in files:
        path = Path(name.lower())
        require(path.name not in {"local.properties", "keystore.properties", "signing.properties", ".env"}
                and not path.name.startswith(".env.") and ".mimosa" not in path.parts
                and path.suffix not in {".jks", ".keystore", ".p12", ".pfx", ".key", ".pem"},
                f"Local file tracked: {name}")

    palette = {"launch_bg": "#0A0A0B", "md_background": "#0A0A0B", "md_primary": "#F1F667",
               "bg_gray": "#141416", "bg_popup": "#1D1D20"}
    res = Path("app/src/main/res")
    check_translations(res)
    found_api = False
    for folder in res.glob("values*"):
        colors = {}
        for xml in folder.glob("*.xml"):
            root = ET.parse(xml).getroot()
            for array in root.findall("*[@name='api']"):
                require(array.tag in {"array", "string-array"} and not len(array),
                        f"Bundled subscription in {xml}")
                found_api |= folder.name == "values"
            for color in root.findall("color"):
                key = color.get("name")
                if key in palette:
                    colors[key] = color.text.upper()
                    require(colors[key] == palette[key], f"Unexpected {key} in {xml}")
        if folder.name in ("values", "values-night"):
            require(colors == palette, f"Incomplete palette in {folder}")
    require(found_api, "Missing default subscription array")


def check_lint(strict=False):
    report = ET.parse("app/build/reports/lint-results-debug.xml").getroot()
    require(report.tag == "issues", "Unexpected Android lint report")
    failures = []
    for issue in report.findall("issue"):
        rule = issue.get("id")
        if rule != "WrongThread" and issue.get("severity", "").lower() not in {"fatal", "error"}:
            continue
        location = issue.find("location")
        where = location.attrib if location is not None else {}
        file = where.get("file", "?").replace("\\", "/")
        detail = f"{file}:{where.get('line', '?')} [{rule}] {issue.get('message')}"
        failures.append(detail)
    require(not failures, "\n".join(failures))
    if strict:
        print("Lint errors: 0, warnings:", len(report.findall("issue[@severity='Warning']")))


def check_native_pages(archive, require_16k):
    libraries = {n for n in archive.namelist() if n.startswith("lib/arm64-v8a/") and n.endswith(".so")}
    require("lib/arm64-v8a/libconceal.so" not in libraries, "Legacy Conceal crashes on 16 KiB startup")
    for module in NATIVE_MODULES:
        require(f"lib/arm64-v8a/{module}" in libraries, f"Missing native module: {module}")
    incompatible = []
    for name in sorted(libraries):
        with archive.open(name) as library:
            header = library.read(64)
            require(len(header) == 64 and header[:6] == b"\x7fELF\x02\x01"
                    and struct.unpack_from("<HH", header, 16) == (3, 183), f"Invalid ARM64 library: {name}")
            offset, = struct.unpack_from("<Q", header, 32)
            size, count = struct.unpack_from("<HH", header, 54)
            require(size == 56 and count > 0 and offset + size * count <= archive.getinfo(name).file_size,
                    f"Invalid ELF program headers: {name}")
            library.seek(offset)
            segments = struct.iter_unpack("<IIQQQQQQ", library.read(size * count))
            loads = [segment for segment in segments if segment[0] == 1]
            require(loads, f"No ELF LOAD segments: {name}")
            if any(s[7] < 16384 or s[7] & (s[7] - 1) or (s[2] - s[3]) % s[7] for s in loads):
                incompatible.append(Path(name).name)
    if incompatible:
        message = "16 KiB ELF alignment required before public release: " + ", ".join(incompatible)
        require(not require_16k, message)
        print("WARNING:", message)
    else:
        print(f"16 KiB ELF alignment verified for {len(libraries)} ARM64 libraries")


def check_apk(variant, verify_signature, require_16k=False):
    directory = Path("app/build/outputs/apk") / variant
    metadata = json.loads((directory / "output-metadata.json").read_text(encoding="utf-8"))
    require(metadata["variantName"] == variant, f"Wrong APK variant in {directory}")
    element, = metadata["elements"]
    require(re.fullmatch(r"[\w.-]+\.apk", element["outputFile"]), "Invalid APK filename")
    apk = directory / element["outputFile"]
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    require(sdk, "Set ANDROID_HOME to the Android SDK directory")
    tools = Path(sdk) / "build-tools/36.0.0"
    aapt = tools / ("aapt.exe" if os.name == "nt" else "aapt")
    badging = subprocess.check_output([aapt, "dump", "badging", apk], encoding="utf-8")
    package = dict(re.findall(r"(\w+)='([^']*)'", badging.splitlines()[0]))
    require(package["name"] == metadata["applicationId"] == APP_IDS[variant], f"Wrong application ID in {apk}")
    for key in ("versionName", "versionCode"):
        require(package[key] == str(element[key]), f"Incorrect {key} in {apk}")
    labels = re.findall(r"^application-label[^:]*:'(.*)'$", badging, re.MULTILINE)
    require(set(labels) == {"LumaPlay"}, f"Incorrect localized labels in {apk}")
    require("native-code: 'arm64-v8a'" in badging.splitlines(), f"Unexpected ABI in {apk}")
    require("sdkVersion:'24'" in badging.splitlines(), f"Unexpected minSdk in {apk}")
    require("targetSdkVersion:'36'" in badging.splitlines(), f"Unexpected targetSdk in {apk}")
    permissions = set(re.findall(r"^uses-permission[^:]*: name='android\.permission\.([^']+)'", badging, re.MULTILINE))
    forbidden = {p for p in permissions if p.endswith("_EXTERNAL_STORAGE") or p.startswith("READ_MEDIA_")}
    require(not forbidden, f"Unexpected shared storage access: {sorted(forbidden)}")
    needed = {"FOREGROUND_SERVICE", "FOREGROUND_SERVICE_MEDIA_PLAYBACK", "FOREGROUND_SERVICE_DATA_SYNC"}
    require(needed <= permissions, f"Missing foreground service permissions: {needed - permissions}")
    zipalign = tools / ("zipalign.exe" if os.name == "nt" else "zipalign")
    subprocess.run([zipalign, "-c", "-P", "16", "4", apk], check=True)
    with ZipFile(apk) as z:
        check_native_pages(z, require_16k)
        # A rebuilt native library and its bundled notices must travel together.
        originals = {}
        for module in ("player", "quickjs"):
            main = Path(module, "src/main")
            for lib in (main / "jniLibs/arm64-v8a").glob("*.so"):
                originals["lib/arm64-v8a/" + lib.name] = lib
            for asset in (main / "assets/third_party").rglob("*"):
                if asset.is_file():
                    originals[asset.relative_to(main).as_posix()] = asset
        packaged = [n for n in z.namelist() if n.endswith(".so") or
                    (n.startswith("assets/third_party/") and not n.endswith("/"))]
        require(sorted(originals) == sorted(packaged), "Unexpected or missing native components")
        for name, original in originals.items():
            require(z.read(name) == original.read_bytes(), f"Native component differs from source tree: {name}")
        with ZipFile("app/libs/commons-lang3-3.12.0.jar") as commons:
            notices = {"AGPL-3.0.txt": Path("LICENSE").read_bytes(),
                       "brotli-LICENSE.txt": Path("docs/provenance/brotli/LICENSE").read_bytes()}
            for name in ("LICENSE.txt", "NOTICE.txt"):
                notices["commons-lang3-" + name] = commons.read("META-INF/" + name)
        for name, original in notices.items():
            path = "assets/licenses/" + name
            require(original and path in z.namelist() and z.read(path) == original,
                    f"Missing or modified {path} in {apk}")
        # RawResourceDataSource needs an uncompressed file descriptor in the APK.
        sample = Path("app/src/main/res/raw/moonrise.mp4").read_bytes()
        require(any(item.compress_type == 0 and item.file_size == len(sample) and z.read(item) == sample
                    for item in z.infolist()), f"Missing or compressed sample in {apk}")
        require(not any(n.startswith("assets/builtin/") for n in z.namelist()), "Built-in sources")
        if variant == "release":
            require(z.getinfo("assets/dexopt/baseline.prof").file_size > 0, "Missing baseline profile")
    java = Path(os.environ["JAVA_HOME"]) / "bin/java" if os.environ.get("JAVA_HOME") else "java"
    command = [java, "-jar", tools / "lib/apksigner.jar", "verify", apk]
    if verify_signature or variant == "debug":
        subprocess.run(command, check=True)
        print(f"Verified signed APK: {apk}")
    else:
        result = subprocess.run(command, capture_output=True)
        errors = {line for line in result.stderr.splitlines() if line.startswith(b"ERROR:")}
        require(result.returncode == 1 and errors
                and errors <= {b"ERROR: Missing META-INF/MANIFEST.MF", b"ERROR: No JAR signatures"},
                f"Expected an unsigned release in {apk}. Use --release for signed builds.")
        print(f"Checked unsigned APK: {apk}")
    return apk


if __name__ == "__main__":
    os.chdir(ROOT)
    parser = argparse.ArgumentParser()
    parser.add_argument("--unsigned-release", action="store_true")
    parser.add_argument("--lint", action="store_true")
    parser.add_argument("--strict", action="store_true", help="Check lint and require 16 KiB ELF alignment")
    parser.add_argument("--require-16k", action="store_true", help="Require 16 KiB ELF alignment for public release")
    parser.add_argument("variants", nargs="*")
    args = parser.parse_args()
    check_sources()
    if args.lint or args.strict:
        check_lint(args.strict)
    for variant in args.variants:
        require(variant in APP_IDS, f"Invalid variant: {variant}")
        check_apk(variant, variant == "debug" or not args.unsigned_release, args.strict or args.require_16k)
