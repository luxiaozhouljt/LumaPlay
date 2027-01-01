"""Rebuild the arm64 library independently of Gradle, from pinned sources."""

import argparse
from concurrent.futures import ThreadPoolExecutor
import hashlib
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
from zipfile import ZipFile


HERE = Path(__file__).resolve().parent
MAIN = HERE.parent / "src/main"
OUTPUT = MAIN / "jniLibs/arm64-v8a/libquickjs-android-wrapper.so"
NDK = "28.2.13676358"
WRAPPER = ("HarlonWang", "quickjs-wrapper", "7a204cfa5b366770b4fe7d083b31161aba6073fd",
           "e1b283118ac4ceac14eaf69b5adea4348e5384429279cc598e2a4382c512a9e7")
ENGINE = ("openwebf", "quickjs", "52893a16038ea55964e0bf59ba65afad830c3509",
          "46ea3bff2a8d260a5f34c42681eee99f571fcc2d9601edd56ecf8ecd26ad97c6")


def unpack(source, cache, work):
    owner, repo, commit, expected = source
    archive = cache / f"{repo}-{commit}.zip"
    if not archive.exists():
        url = f"https://codeload.github.com/{owner}/{repo}/zip/{commit}"
        download = work / f"{repo}.zip"
        subprocess.run(["curl", "-fsSL", "--proto", "=https", "--retry", "2",
                        "--max-time", "90", url, "-o", download], check=True)
        if hashlib.sha256(download.read_bytes()).hexdigest() != expected:
            raise SystemExit(f"Unexpected SHA-256 for {url}")
        download.replace(archive)
    if hashlib.sha256(archive.read_bytes()).hexdigest() != expected:
        raise SystemExit(f"Unexpected SHA-256 for {archive}")
    with ZipFile(archive) as z:
        z.extractall(work)
    return work / archive.stem


def verify(library, bindir):
    dynamic = subprocess.check_output(
        [bindir / "llvm-readelf", "-dW", library], text=True)
    needed = set(re.findall(r"Shared library: \[([^\]]+)\]", dynamic))
    if f"Library soname: [{OUTPUT.name}]" not in dynamic or needed != {
            "liblog.so", "libm.so", "libdl.so", "libc.so"}:
        raise SystemExit("Unexpected native library name or dependencies")
    segments = subprocess.check_output(
        [bindir / "llvm-readelf", "-lW", library], text=True)
    loads = [line.split() for line in segments.splitlines() if line.strip().startswith("LOAD ")]
    if not loads or any(int(row[-1], 16) < 16384 or
                        (int(row[1], 16) - int(row[2], 16)) % 16384 for row in loads):
        raise SystemExit("Invalid 16 KiB PT_LOAD alignment")
    symbols = subprocess.check_output(
        [bindir / "llvm-nm", "--defined-only", "--dynamic", library], text=True)
    exports = set(re.findall(r"Java_com_whl_quickjs_\w+", symbols))
    expected = set()
    for cls in ("wrapper/QuickJSContext", "android/QuickJSLoader"):
        source = (MAIN / f"java/com/whl/quickjs/{cls}.java").read_text(encoding="utf-8")
        for name in re.findall(r"\bnative\s+[\w\[\]]+\s+(\w+)\(", source):
            expected.add("Java_com_whl_quickjs_" + cls.replace("/", "_") + "_" + name)
    if len(expected) != 28 or exports != expected:
        raise SystemExit(f"Unexpected JNI exports: {exports ^ expected}")
    print(f"{len(exports)} JNI exports, PT_LOAD alignment {[row[-1] for row in loads]}")
    print(f"SHA-256 {hashlib.sha256(library.read_bytes()).hexdigest()}")


def build(work, cache, bindir):
    wrapper = unpack(WRAPPER, cache, work)
    engine = unpack(ENGINE, cache, work)
    shutil.copytree(engine, wrapper / "native/quickjs", dirs_exist_ok=True)
    # Keep git apply inside the extracted sources, even for an in-repo cache.
    patch = (HERE / "wrapper.patch").read_text(encoding="utf-8")
    subprocess.run(["git", "apply", "--ignore-space-change"], input=patch.encode(),
                   env={**os.environ, "GIT_CEILING_DIRECTORIES": str(work)},
                   cwd=wrapper, check=True)
    shutil.copyfile(HERE / "engine.c", wrapper / "native/quickjs/src/engine.c")
    shutil.copyfile(HERE / "lumaplay.inc", wrapper / "native/cpp/lumaplay.inc")
    # engine.c includes module.c to access the private module namespace.
    cmake = (engine / "src/CMakeLists.txt").read_text(encoding="utf-8")
    core = re.findall(r"^ +([\w/.\-]+\.c)$", cmake, flags=re.MULTILINE)
    sources = ["native/quickjs/src/" + src for src in core
               if src not in ("core/module.c", "libbf.c")] + [
        "native/quickjs/src/engine.c",
        "native/cpp/quickjs_context_jni.cpp", "native/cpp/quickjs_wrapper.cpp",
        "wrapper-android/src/main/cpp/quickjs_android.cpp",
    ]
    target = "--target=aarch64-linux-android21"
    flags = [target, "-O2", "-fPIC", "-DNDEBUG", '-DCONFIG_VERSION="2021-03-27"',
             "-ffunction-sections", "-fdata-sections", "-fvisibility=hidden",
             "-D_GNU_SOURCE", "-Inative/quickjs/include", "-iquotenative/quickjs"]

    def compile_source(src):
        obj = Path(src).stem + ".o"
        cpp = src.endswith(".cpp")
        compiler = bindir / ("clang++" if cpp else "clang")
        standard = "-std=c++17" if cpp else "-std=gnu11"
        subprocess.run([compiler, standard, *flags, "-c", src, "-o", obj],
                       cwd=wrapper, check=True)
        return obj

    with ThreadPoolExecutor(max_workers=4) as pool:
        objects = list(pool.map(compile_source, sources))
    library = work / OUTPUT.name
    subprocess.run([bindir / "clang++", target, "-shared", "-static-libstdc++",
                    "-Wl,--no-undefined,--gc-sections,-z,max-page-size=16384,-z,common-page-size=16384",
                    "-Wl,--build-id=sha1,-soname," + OUTPUT.name, *objects,
                    "-llog", "-lm", "-o", library], cwd=wrapper, check=True)
    subprocess.run([bindir / "llvm-strip", "--strip-unneeded", library], check=True)
    verify(library, bindir)
    return library


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--write", action="store_true", help="replace the checked-in arm64 .so")
    parser.add_argument("--cache", type=Path, default=Path(tempfile.gettempdir()) / "quickjs34")
    args = parser.parse_args()
    host = "windows-x86_64" if os.name == "nt" else "linux-x86_64"
    bindir = Path(os.environ["ANDROID_HOME"]) / "ndk" / NDK / "toolchains/llvm/prebuilt" / host / "bin"
    cache = args.cache.resolve()
    cache.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=cache) as work:
        library = build(Path(work), cache, bindir)
        if args.write:
            shutil.copyfile(library, OUTPUT)
            print(f"Updated {OUTPUT}")
        elif OUTPUT.read_bytes() != library.read_bytes():
            raise SystemExit("Different from checked-in library. Use --write to update it.")


if __name__ == "__main__":
    main()
