#!/usr/bin/env python3
"""为无头验收准备一份可被 Forge 1.12.2 加载的 ReplayMod jar。

背景：官方 1.12.2-2.6.24 的发布 jar 里带有 shaded 依赖的
`META-INF/versions/9/**`（Java 9 multi-release 变体，class 版本 53）。
Forge 1.12.2 的 ASM 5.2 只能读到 Java 8（版本 52），一旦解析这些条目就会抛
`IllegalArgumentException`，整个 jar 被判为 "failed to read properly" 而忽略。

这些条目只在 Java 9+ 运行时生效，Java 8 永远用不到，因此这里生成一份**只删掉这些
条目、其余字节原样保留**的副本，仅用于 CI 的无头验证；
面向用户的安装方式仍然是官方原版 jar（见 docs/INSTALL.md）。

用法：prepare_headless_replaymod.py <源 jar> <输出 jar>
"""
import hashlib
import os
import sys
import zipfile

EXPECTED_SHA256 = "98ad0d9dcac1bb3d7a139444dec7c588c9b3e1e299db423d6ab4bc137769c122"


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def is_multi_release(name):
    return "META-INF/versions/" in name


def main():
    if len(sys.argv) != 3:
        print(__doc__)
        return 2
    src, dst = sys.argv[1], sys.argv[2]

    digest = sha256(src)
    print("source sha256:", digest)
    if digest != EXPECTED_SHA256:
        print("::error::ReplayMod jar sha256 不符，拒绝继续（期望 %s）" % EXPECTED_SHA256)
        return 1

    os.makedirs(os.path.dirname(os.path.abspath(dst)), exist_ok=True)
    removed = []
    with zipfile.ZipFile(src) as zin, zipfile.ZipFile(dst, "w", zipfile.ZIP_DEFLATED) as zout:
        for item in zin.infolist():
            if is_multi_release(item.filename):
                removed.append(item.filename)
                continue
            zout.writestr(item, zin.read(item.filename))

    print("removed %d multi-release entries:" % len(removed))
    for name in removed:
        print("  -", name)
    print("wrote", dst, os.path.getsize(dst), "bytes")
    return 0


if __name__ == "__main__":
    sys.exit(main())
