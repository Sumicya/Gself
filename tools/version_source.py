#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""号源（§6）：当日号来自最新有效产物名，去号内容哈希只决定这一轮是否出包。

§6 原文：版本格式为五段 yy.m.d.当日号.总序号；月日不带前导零，日期按 +08:00。第四段
当日号不是运行次数：最新有效产物从未过期的 Actions 产物名读取，与它同日则在其当日号上
加 1，跨日从 1 起。计算内容号源时去掉本轮写入的版本号后当场执行 sha256sum；比对用的旧
哈希由下载最新有效产物当场计算，不读接口给的摘要字段；含版本号的整包不作为号源。第五段
总序号固定等于本次 GitHub Actions 工作流的 `github.run_number`，不得从历史产物名称推导，
也不得手工补号或刷号。去号内容哈希与最新有效产物相同就不出包。

源码指纹、树指纹、构建输入哈希都不是号源：工具链变了、APK 变了，指纹还可能不变，
号就会被错误重用，与「不可复现则号涨」相反。判据只认产物本身：当场读 APK 字节。

本轮写入的号在 APK 里只有 manifest 两处：`android:versionName`（字符串）与
`android:versionCode`（整数），由打包器写入；按 AXML 结构解析后整条去掉（不靠字符串
匹配）。去掉后还要把其余条目翻一遍：任何条目里仍查得到版本串都算含号——dex 里的
`BuildConfig.VERSION_NAME` 是编译期常量，会被内联进字符串池，所以代码改成运行期从
模块自己的清单读版本，dex 里没有号。新包含号 → 拒绝出包；最新旧产物含号（旧口径
出的包）→ 不可比，按「不同」处理。

签名不是内容：v2/v3 签名块在 zip 条目之外，本就不进流；v1 的 `META-INF/MANIFEST.MF`
与同目录 `*.SF|*.RSA|*.DSA|*.EC` 排除（CI 每次新生成 debug 密钥；且 v1 清单里嵌着
含号条目的摘要，不排除就永远去不干净）。`META-INF/xposed/**` 是模块自己的文件，照常
计入；AGP 的 `META-INF/com/android/build/gradle/app-metadata.properties` 计入（工具链
变了它变，编号该涨）。

去号内容＝APK 计入条目按名排序，逐条写成 `[名][0][8 字节长度][去号后字节]` 拼成的流，
将该流送给系统 `sha256sum`。zip 压缩流、时间戳、条目录入顺序不进流，同一份内容重出同哈希。

子命令：
  digest <apk>   当场算这枚 APK 的去号哈希（含号就报出来，退出 1）
  candidate      写候选号：今日.当日号（同日＋1，跨日归 1）.GITHUB_RUN_NUMBER
  settle <apk>   新包去号哈希 vs 最新产物（下载后当场算）去号哈希，写 GSELF_UPLOAD：
                 相同 → false（重用日期和当日号，末段仍用本次 run_number，不上传）
                 不同 → true（出新包，号＝候选号）
"""
import io
import os
import re
import struct
import subprocess
import sys
import zipfile
from datetime import datetime, timedelta, timezone
from pathlib import Path

TZ = timezone(timedelta(hours=8))
ANDROID_NS = 'http://schemas.android.com/apk/res/android'
RES_VERSION_CODE = 0x0101021B
RES_VERSION_NAME = 0x0101021C
NAME_RE = re.compile(r'^Gself-(\d{2})\.(1[0-2]|[1-9])\.(3[01]|[12][0-9]|[1-9])\.([1-9]\d*)\.([1-9]\d*)$')
SIGNATURE_SUFFIXES = ('.SF', '.RSA', '.DSA', '.EC')


def _string_pool(data: bytes, pos: int, hdr: int) -> list[str]:
    """解 AXML 字符串池；flags 位 0x100 是 UTF-8，否则 UTF-16LE。"""
    count, _, flags, start, _ = struct.unpack_from('<IIIII', data, pos + 8)
    offsets = struct.unpack_from(f'<{count}I', data, pos + hdr)
    base, utf8, out = pos + start, bool(flags & 0x100), []
    for off in offsets:
        p = base + off
        if utf8:
            p += 2 if data[p] & 0x80 else 1          # 先跳 UTF-16 字符数
            n = data[p]
            p += 1
            if n & 0x80:
                n = ((n & 0x7F) << 8) | data[p]
                p += 1
            out.append(data[p:p + n].decode('utf-8'))
        else:
            n = struct.unpack_from('<H', data, p)[0]
            p += 2
            if n & 0x8000:
                n = ((n & 0x7FFF) << 16) | struct.unpack_from('<H', data, p)[0]
                p += 2
            out.append(data[p:p + 2 * n].decode('utf-16-le'))
    return out


def parse_manifest(data: bytes) -> tuple[str, bytes]:
    """解二进制 AndroidManifest：返回 (版本串, 去掉 versionName／versionCode 后的规范字节)。"""
    if len(data) < 8 or struct.unpack_from('<H', data, 0)[0] != 0x0003:
        sys.exit('AndroidManifest.xml 不是二进制 AXML：号去不干净，拒绝出包')
    pos, strings, resmap, lines, version = 8, None, [], [], None
    while pos < len(data):
        ctype, hdr, size = struct.unpack_from('<HHI', data, pos)
        if size < 8:
            sys.exit(f'AndroidManifest.xml 块长度非法（{size}）：解析不了，拒绝出包')
        if ctype == 0x0001:
            strings = _string_pool(data, pos, hdr)
        elif ctype == 0x0180:
            resmap = list(struct.unpack_from(f'<{(size - hdr) // 4}I', data, pos + hdr))
        elif ctype in (0x0102, 0x0103):
            if strings is None:
                sys.exit('AndroidManifest.xml 字符串池出现在元素之后：解析不了，拒绝出包')
            ns, name = struct.unpack_from('<II', data, pos + 16)
            if ctype == 0x0103:
                lines.append(b'</' + strings[name].encode('utf-8'))
            else:
                astart, asize, count = struct.unpack_from('<HHH', data, pos + 24)
                lines.append(b'<' + strings[name].encode('utf-8'))
                base = pos + 16 + astart
                for i in range(count):
                    a = base + i * asize
                    ans, aname, raw, _, _, vtype, vdata = struct.unpack_from('<IIIHBBI', data, a)
                    rid = resmap[aname] if aname < len(resmap) else 0
                    nm = strings[aname]
                    ns_uri = '' if ans == 0xFFFFFFFF else strings[ans]
                    if (ns_uri == ANDROID_NS and nm in ('versionCode', 'versionCodeMajor', 'versionName')) \
                            or rid in (RES_VERSION_CODE, RES_VERSION_NAME):
                        if nm == 'versionName':
                            version = strings[vdata] if vtype == 0x03 else (
                                strings[raw] if raw != 0xFFFFFFFF else None)
                        continue
                    value = strings[vdata] if vtype == 0x03 else f'0x{vtype:02x}:{vdata:x}'
                    lines.append(f'@{ns_uri}|{nm}|{value}'.encode('utf-8'))
        pos += size
    if version is None:
        sys.exit('AndroidManifest.xml 没读到 android:versionName：号去不干净，拒绝出包')
    return version, b'\n'.join(lines)


def _is_signature(entry: str) -> bool:
    if entry == 'META-INF/MANIFEST.MF':
        return True
    return entry.startswith('META-INF/') and '/' not in entry[len('META-INF/'):] \
        and entry.upper().endswith(SIGNATURE_SUFFIXES)


def sha256sum(content: bytes) -> str:
    """把去号内容流送给系统 sha256sum，不使用 API 摘要或语言库摘要。"""
    result = subprocess.run(['sha256sum'], input=content, capture_output=True)
    if result.returncode:
        sys.exit(f'sha256sum 失败（exit={result.returncode}）：{result.stderr.decode(errors="replace")[:200]}')
    return result.stdout.split(maxsplit=1)[0].decode('ascii')


def de_numbered_digest(apk: bytes) -> tuple[str, str | None, list[str]]:
    """当场算去号哈希：APK 字节 → (版本串, sha256sum 或 None, 仍含号的条目)。"""
    with zipfile.ZipFile(io.BytesIO(apk)) as z:
        names = sorted(z.namelist())
        if 'AndroidManifest.xml' not in names:
            sys.exit('APK 里没有 AndroidManifest.xml：不是可判的产物，拒绝')
        version, manifest = parse_manifest(z.read('AndroidManifest.xml'))
        v = version.encode('utf-8')
        dirty, content = [], bytearray()
        for name in names:
            if _is_signature(name):
                continue
            body = manifest if name == 'AndroidManifest.xml' else z.read(name)
            if v in body:
                dirty.append(name)
            content.extend(name.encode('utf-8') + b'\0' + len(body).to_bytes(8, 'big') + body)
        digest = None if dirty else sha256sum(bytes(content))
        return version, digest, dirty


def artifacts(repo: str) -> list[tuple[str, int]]:
    """现存未过期产物 (名, id)，分页取全；取不到就非 0 退出，不猜。"""
    run = subprocess.run(
        ['gh', 'api', '--paginate', f'repos/{repo}/actions/artifacts?per_page=100', '--jq',
         '.artifacts[] | select(.expired | not) | "\\(.id)\\t\\(.name)"'],
        capture_output=True, text=True)
    if run.returncode != 0:
        sys.exit(f'取产物清单失败（gh 退出码 {run.returncode}）：{run.stderr.strip()[:300]}')
    rows = []
    for line in run.stdout.splitlines():
        if line.strip():
            rid, name = line.split('\t', 1)
            rows.append((name, int(rid)))
    return rows


def latest(rows: list[tuple[str, int]]):
    """最新产物：五段名元组最大者 → (元组键, 版本串, id)；没有则 None。"""
    best = None
    for name, rid in rows:
        m = NAME_RE.match(name)
        if not m:
            continue
        key = tuple(int(x) for x in m.groups())
        if best is None or key > best[0]:
            best = (key, name.split('-', 1)[1], rid)
    return best


def next_version(prev: str | None, today: str, run_number: int) -> str:
    """候选号：第四段按日期递增；第五段严格使用本次 workflow run_number。"""
    if not isinstance(run_number, int) or not 1 <= run_number <= 2_147_483_647:
        raise ValueError(f'非法 GITHUB_RUN_NUMBER：{run_number!r}')
    if prev is None:
        return f'{today}.1.{run_number}'
    parts = prev.split('.')
    if len(parts) == 5 and parts[-1].isdigit() and int(parts[-1]) == run_number:
        return prev
    daily = int(parts[3]) + 1 if '.'.join(parts[:3]) == today else 1
    return f'{today}.{daily}.{run_number}'


def previous_apk(repo: str, rid: int) -> bytes:
    """下载产物压缩包，取里面那枚 APK 的字节；取不到就非 0，不拿空当相同。"""
    run = subprocess.run(['gh', 'api', f'repos/{repo}/actions/artifacts/{rid}/zip'], capture_output=True)
    if run.returncode != 0:
        # gh 可能把短时签名下载地址写入 stderr；仅报告退出码，不泄漏 URL。
        sys.exit(f'下载最新产物 {rid} 失败（gh 退出码 {run.returncode}）')
    with zipfile.ZipFile(io.BytesIO(run.stdout)) as z:
        apks = [n for n in z.namelist() if n.endswith('.apk')]
        if len(apks) != 1:
            sys.exit(f'产物 {rid} 里应当恰好一枚 APK，实得 {apks}')
        return z.read(apks[0])


def settle_decision(repo: str, version: str, apk: bytes, run_number: int) -> tuple[bool, str, str]:
    """返回 (是否出新包, 最终版本号, 判定说明)；总序号始终是本次 run_number。"""
    if not isinstance(run_number, int) or not 1 <= run_number <= 2_147_483_647:
        sys.exit(f'非法 GITHUB_RUN_NUMBER：{run_number!r}')
    parts = version.split('.')
    if len(parts) != 5 or not parts[-1].isdigit() or int(parts[-1]) != run_number:
        sys.exit(f'候选号末段必须等于本次 GITHUB_RUN_NUMBER={run_number}：{version}')
    _, cur, dirty = de_numbered_digest(apk)
    if dirty:
        left = '、'.join(dirty)
        sys.exit(f'新包去号没去干净：{version} 还留在这些条目里 {left}——含号整包不当号源，拒绝出包')
    best = latest(artifacts(repo))
    if best is None:
        return True, version, f'无现存产物可比（去号哈希 {cur}）→ 出新包'
    _, prev_version, rid = best
    _, prev, _ = de_numbered_digest(previous_apk(repo, rid))
    if prev is None:
        return True, version, f'最新产物 {prev_version} 含号（旧口径的包），去号哈希不可算 → 不可比，出新包'
    if prev == cur:
        previous_parts = prev_version.split('.')
        reused = '.'.join(previous_parts[:4] + [str(run_number)])
        return False, reused, f'去号哈希与最新产物 {prev_version} 相同（{cur}）→ 重用日期和当日号；末段取本次 run_number={run_number}，不上传'
    return True, version, f'去号哈希 本轮 {cur} ≠ 最新产物 {prev_version} {prev} → 内容变化，出新包 {version}'


def write_env(values: dict[str, str]) -> None:
    path = os.environ.get('GITHUB_ENV')
    if path:
        with open(path, 'a') as env:
            for key, value in values.items():
                env.write(f'{key}={value}\n')
    else:
        print(' '.join(f'{k}={v}' for k, v in values.items()))


def main() -> int:
    cmd = sys.argv[1] if len(sys.argv) > 1 else ''
    if cmd == 'digest':
        version, digest, dirty = de_numbered_digest(Path(sys.argv[2]).read_bytes())
        if dirty:
            left = '、'.join(dirty)
            print(f'含号整包不当号源：{version} 还留在 {left}')
            return 1
        print(f'去号哈希：版本 {version} → {digest}')
    elif cmd == 'candidate':
        now = datetime.now(TZ)
        today = f'{now.year % 100}.{now.month}.{now.day}'
        best = latest(artifacts(os.environ['REPO']))
        prev = best[1] if best else None
        run_number = int(os.environ.get('GITHUB_RUN_NUMBER', '0'))
        version = next_version(prev, today, run_number)
        print(f'候选号：最新产物 {prev or "无"} → {version}')
        write_env({'GSELF_VERSION': version, 'VERSION_NAME': version, 'VERSION_CODE': str(run_number)})
    elif cmd == 'settle':
        upload, version, why = settle_decision(
            os.environ['REPO'], os.environ['GSELF_VERSION'], Path(sys.argv[2]).read_bytes(),
            int(os.environ.get('GITHUB_RUN_NUMBER', '0')))
        print('定号：' + why)
        run_number = int(os.environ.get('GITHUB_RUN_NUMBER', '0'))
        write_env({'GSELF_UPLOAD': 'true' if upload else 'false', 'GSELF_VERSION': version,
                   'VERSION_NAME': version, 'VERSION_CODE': str(run_number)})
    else:
        print(__doc__)
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
