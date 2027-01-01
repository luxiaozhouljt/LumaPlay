"""Rebuild the bundled Ant Media client without Gradle or a running Android device."""
import argparse
import hashlib
import io
import re
import subprocess
import tempfile
import urllib.request
import zipfile
from pathlib import Path


PLAYER = Path(__file__).resolve().parents[1]
ASSETS = PLAYER / "src/main/assets/third_party/rtmp"
COMMIT = "3af67842f517f9c6bbd22b961878624d0c44b713"
NDK = "28.2.13676358"
TARGETS = {"arm64-v8a": "aarch64-linux-android21", "armeabi-v7a": "armv7a-linux-androideabi21"}
LIB = "librtmp-jni.so"


def archive(cache, name, url, digest):
    path = cache / name
    if path.is_file():
        data = path.read_bytes()
    else:
        with urllib.request.urlopen(url, timeout=60) as response:
            data = response.read()
    if hashlib.sha256(data).hexdigest() != digest:
        raise SystemExit(f"{name}: SHA-256 mismatch")
    if not path.is_file():
        cache.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)
    return zipfile.ZipFile(io.BytesIO(data))


def sources(upstream):
    output = io.BytesIO()
    with zipfile.ZipFile(output, "w") as bundle:
        for path in sorted(upstream.namelist()):
            name = path.split("/", 1)[1]
            if name not in ("LICENSE", "rtmp-client/CMakeLists.txt") and not (
                name.startswith("rtmp-client/src/main/") and name.endswith((".c", ".h", ".java", "/COPYING"))
            ):
                continue
            entry = zipfile.ZipInfo(name)
            entry.create_system = 3
            bundle.writestr(entry, upstream.read(path), compress_type=zipfile.ZIP_DEFLATED)
    return output.getvalue()


def native(tools, src, target, original):
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        reference, output = tmp / "upstream.so", tmp / LIB
        reference.write_bytes(original)
        # Match the source list, include path and definitions in Ant Media's CMakeLists.txt.
        units = re.findall(r"src/main/cpp/[\w/.-]+\.c\b", (src / "CMakeLists.txt").read_text())
        subprocess.run([
            tools / "clang", f"--target={target}", "-shared", "-fPIC", "-O2", "-DNDEBUG",
            # xiecc_rtmp.c uses memcpy without including its C99 declaration.
            "-DNO_CRYPTO", "-Isrc/main/cpp/librtmp", "-include", "string.h", "-fstack-protector-strong",
            "-Wl,-z,max-page-size=16384,-z,relro,-z,now,--no-undefined,--build-id=sha1",
            f"-Wl,-soname,{LIB}", "-s", *units, "-llog", "-lm", "-o", output,
        ], cwd=src, check=True)

        def exports(path):
            names = subprocess.check_output([tools / "llvm-nm", "-D", "--defined-only", "-j", path], text=True)
            return {name for name in names.splitlines() if name.startswith("Java_")}

        expected = exports(reference)
        if len(expected) != 17 or exports(output) != expected:
            raise SystemExit(f"{target}: JNI exports differ from 3.2.0")
        def headers(path):
            return subprocess.check_output([tools / "llvm-readelf", "-dlW", path], text=True)

        def libraries(header):
            return sorted(re.findall(r"\((?:NEEDED|SONAME)\).*?\[(.*?)\]", header))

        rebuilt = headers(output)
        if libraries(rebuilt) != libraries(headers(reference)):
            raise SystemExit(f"{target}: shared library names differ from 3.2.0")
        segments = [line.split() for line in rebuilt.splitlines() if line.lstrip().startswith("LOAD ")]
        loads = [int(segment[-1], 0) for segment in segments]
        if not loads or min(loads) < 16384 or any(
            (int(segment[2], 0) - int(segment[1], 0)) % 16384 for segment in segments
        ):
            raise SystemExit(f"{target}: invalid LOAD alignment {loads}")
        print(f"{target}: {len(expected)} JNI exports, LOAD {loads}")
        return output.read_bytes()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ndk", type=Path, required=True, help=f"NDK {NDK} root")
    parser.add_argument("--cache", type=Path, default=PLAYER / "build/rtmp-downloads")
    parser.add_argument("--write", action="store_true", help="replace bundled files after successful checks")
    args = parser.parse_args()
    ndk = args.ndk.resolve()
    if f"Pkg.Revision = {NDK}" not in (ndk / "source.properties").read_text():
        parser.error(f"Expected NDK {NDK}")
    tools, = (ndk / "toolchains/llvm/prebuilt").glob("*/bin")
    with archive(
        args.cache, "original.aar",
        "https://repo.maven.apache.org/maven2/io/antmedia/rtmp-client/3.2.0/rtmp-client-3.2.0.aar",
        "f929f7ec4689d5481dcf609429b34ed3cc046afe9a118730f78b1d69478a7edb",
    ) as aar, archive(
        args.cache, "src.zip",
        f"https://codeload.github.com/ant-media/LibRtmp-Client-for-Android/zip/{COMMIT}",
        "2dc71ded3ac2eceeab74625471095abe4afe4f335236a3edd0465bb1cdc94552",
    ) as upstream, tempfile.TemporaryDirectory() as tmp:
        bundle = sources(upstream)
        with zipfile.ZipFile(io.BytesIO(bundle)) as source:
            source.extractall(tmp)
        src = Path(tmp) / "rtmp-client"
        files = {
            PLAYER / "libs/rtmp-client-3.2.0.jar": aar.read("classes.jar"),
            ASSETS / "source.zip": bundle,
            ASSETS / "Apache-2.0.txt": (Path(tmp) / "LICENSE").read_bytes(),
            ASSETS / "LGPL-2.1.txt": (src / "src/main/cpp/librtmp/COPYING").read_bytes(),
        }
        for abi, target in TARGETS.items():
            original = aar.read(f"jni/{abi}/{LIB}")
            files[PLAYER / "src/main/jniLibs" / abi / LIB] = native(tools, src, target, original)
    for path, data in files.items():
        print(hashlib.sha256(data).hexdigest(), path.relative_to(PLAYER))
        if args.write:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
        elif not path.is_file() or path.read_bytes() != data:
            raise SystemExit(f"Rebuild differs from {path}")


if __name__ == "__main__":
    main()
