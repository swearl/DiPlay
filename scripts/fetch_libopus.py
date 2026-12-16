#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""拉取 opus-1.3.1 源码并裁剪出 NDK 编译所需目录。

libopus 第三方源码不提交进 git（shared/.gitignore 已排除整个 src/main/jni/libopus/ 目录），
clean checkout / 换机器后编译前必须先运行本脚本：

    python scripts/fetch_libopus.py

只保留 NDK 编译需要的 celt/ silk/ src/ include/ 四个目录（约 225 个文件），
tests/demos/doc 等均不落盘；目标目录已存在时先清空再解压（幂等）。
"""

import hashlib
import io
import shutil
import sys
import tarfile
import urllib.request
from pathlib import Path, PurePosixPath

OPUS_VERSION = "1.3.1"
SOURCE_TOP = f"opus-{OPUS_VERSION}"

# 官方发布镜像（Mozilla），tarball 内容固定，sha256 强校验
PRIMARY_URL = f"https://archive.mozilla.org/pub/opus/opus-{OPUS_VERSION}.tar.gz"
PRIMARY_SHA256 = "65b58e1e25b2a114157014736a3d9dfeaad8d41be1c8179866f144a2fb44ff9d"
# GitHub tag 归档兜底（codeload 动态打包，无固定 sha256，仅校验解压完整性）
FALLBACK_URL = f"https://github.com/xiph/opus/archive/refs/tags/v{OPUS_VERSION}.tar.gz"

# NDK 编译需要的目录
KEEP_DIRS = ("celt", "silk", "src", "include")
# 预期文件数（用于人工核对裁剪结果）
EXPECTED_FILE_COUNT = (200, 260)

REPO_ROOT = Path(__file__).resolve().parent.parent
TARGET = REPO_ROOT / "shared" / "src" / "main" / "jni" / "libopus"


def download(url: str) -> bytes:
    print(f"下载 {url}")
    request = urllib.request.Request(
        url, headers={"User-Agent": f"DiPlay-Freescale-fetch-libopus/1.0 (opus-{OPUS_VERSION})"}
    )
    with urllib.request.urlopen(request, timeout=120) as response:
        return response.read()


def fetch_tarball() -> bytes:
    """优先官方镜像（sha256 强校验），失败换 GitHub 归档兜底。"""
    try:
        data = download(PRIMARY_URL)
        digest = hashlib.sha256(data).hexdigest()
        if digest != PRIMARY_SHA256:
            raise ValueError(f"sha256 不匹配：期望 {PRIMARY_SHA256}，实际 {digest}")
        print(f"sha256 校验通过 {digest}")
        return data
    except Exception as error:
        print(f"官方镜像拉取失败（{error}），改用 GitHub 归档兜底")
    data = download(FALLBACK_URL)
    if not data:
        raise SystemExit("GitHub 兜底下载为空")
    return data


def checked_members(members):
    """安全解压：拒绝绝对路径与 .. 成员（防路径穿越）。"""
    for member in members:
        parts = PurePosixPath(member.name).parts
        if member.name.startswith("/") or ".." in parts:
            raise SystemExit(f"压缩包包含不安全路径，已中止：{member.name}")
        yield member


def extract(data: bytes, wanted: str) -> dict:
    """取压缩包中 <顶层目录>/<wanted>/ 下所有文件，返回 {相对 libopus 的路径: 内容}。"""
    files = {}
    with tarfile.open(fileobj=io.BytesIO(data), mode="r:gz") as tar:
        members = list(checked_members(tar.getmembers()))
        tops = {member.name.split("/", 1)[0] for member in members if member.isfile()}
        if len(tops) != 1:
            raise SystemExit(f"压缩包顶层目录异常：{sorted(tops)}")
        prefix = f"{tops.pop()}/{wanted}/"
        for member in members:
            if not member.isfile() or not member.name.startswith(prefix):
                continue
            file = tar.extractfile(member)
            if file is None:
                continue
            relative = member.name[len(prefix):]
            if relative:
                files[f"{wanted}/{relative}"] = file.read()
    if not files:
        raise SystemExit(f"压缩包中未找到 {prefix}，下载源内容可能已变更")
    return files


def main() -> int:
    print(f"目标目录：{TARGET}")
    if TARGET.exists():
        shutil.rmtree(TARGET)

    data = fetch_tarball()
    files = {}
    for wanted in KEEP_DIRS:
        files.update(extract(data, wanted))

    for relative, content in files.items():
        path = TARGET / relative
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(content)

    print(f"完成：写入 {len(files)} 个文件到 {TARGET}")
    low, high = EXPECTED_FILE_COUNT
    if not low <= len(files) <= high:
        print(f"警告：文件数 {len(files)} 与预期约 225 偏差较大，请人工确认")
    return 0


if __name__ == "__main__":
    sys.exit(main())
