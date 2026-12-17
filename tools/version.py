#!/usr/bin/env python3
"""算版本号并写进 GITHUB_ENV：五段 `yy.m.d.当日号.总序号`。

**号源是产物内容，不是运行次数**（规范「13 号源」，2026-11-28 起）：
内容＝产物 SHA-256。与最新产物相同就重用该号，不同才涨当日号。
纯文档、纯 `tools/`、纯 `.github/` 的改动不进包，产物哈希不变，也就不涨号。

总序号取最新产物名里的总序号＋1，**不读运行历史**；没有产物则当日号和总序号都从 1 起。

`VERSION_CODE` 例外：它必须单调递增，否则 Android 拒绝覆盖安装（装过 130 的机器装不上 1）。
所以 `VERSION_CODE` 仍取 `run_number`，和五段名里的总序号**脱钩**——两者含义不同，
前者是安装序，后者是内容序。

为什么构建前只能用代理：版本号要作为 `versionName` 写进 APK，APK 的 SHA-256 又包含它，
所以「产物哈希」在构建那一刻之前根本不存在，没法拿来判重。本脚本因此只做**构建前**这段：
用「进包文件的树指纹」当**代理**，定候选号（内容同最新产物就复用其当日号，否则取新号）。

代理会偏，实测记录（2026-12-02）：只改本文件里一个 `print` 前缀，不进包，
APK 仍从 312,566 B 变成 312,564 B——因为 versionName 本身进了包，号变了内容就变了。
也就是说**号与内容是互相决定的**：真判据是产物文件当场 `sha256sum`（§6 明写「不读接口字段」），
树指纹只能缩小范围。产物上传后要拿文件重算一次哈希，与已有产物比，相同就说明该复用。

取不到运行历史就非 0 退出：宁可不出包，也不退回「按运行次数编号」那种自欺的算法。
"""
import hashlib
import json
import os
import re
import subprocess
import sys
from datetime import datetime, timedelta, timezone

TZ = timezone(timedelta(hours=8))
SHAPE = r'\d{2}\.(1[0-2]|[1-9])\.(3[01]|[12][0-9]|[1-9])\.([1-9]\d*)\.([1-9]\d*)'
ARTIFACT = 'Gself'
# shortcut: 指纹只覆盖这六条路径，漏判会是「改了别的文件却沿用旧号」；构建脚本换了位置才需升级
PACKAGED = ('app', 'gradle', 'build.gradle.kts', 'settings.gradle.kts', 'gradle.properties', 'gradlew')


def local_day(stamp: str) -> str:
    """月与日不补零，也不靠 `%-m` / `%-d`（非 glibc 平台不生效）：直接整数拼接。"""
    d = datetime.fromisoformat(stamp).astimezone(TZ)
    return f'{d.year % 100}.{d.month}.{d.day}'


def fetch(endpoint: str, key: str) -> list:
    p = subprocess.run(['gh', 'api', f'{endpoint}'], capture_output=True, text=True)
    if p.returncode != 0:
        sys.exit(f'取号接口 {endpoint} 失败（{p.returncode}）：{p.stderr.strip()[:300]}')
    return json.loads(p.stdout)[key]


def write_env(version: str, run_number: int) -> None:
    if not re.fullmatch(SHAPE, version):
        sys.exit(f'版本不合五段不补零口径：{version}')
    with open(os.environ['GITHUB_ENV'], 'a') as env:
        env.write(f'VERSION_NAME={version}\nVERSION_CODE={run_number}\n')


def tree_lines_local(sha: str) -> list[str]:
    p = subprocess.run(['git', 'ls-tree', '-r', sha, '--', *PACKAGED], capture_output=True, text=True)
    if p.returncode != 0:
        sys.exit(f'取本地树 {sha} 失败：{p.stderr.strip()[:200]}')
    return [line for line in p.stdout.splitlines() if line.strip()]


def tree_lines_api(repo: str, sha: str) -> list[str]:
    """浅克隆里取不到旧提交，改问 API；只留进包路径，输出与 `git ls-tree -r` 同形。"""
    p = subprocess.run(['gh', 'api', f'repos/{repo}/git/trees/{sha}?recursive=1'],
                       capture_output=True, text=True)
    if p.returncode != 0:
        sys.exit(f'取树 {sha} 失败（{p.returncode}）：{p.stderr.strip()[:200]}  '
                 f'——§6 要求按内容编号，取不到内容就不出包')
    data = json.loads(p.stdout)
    if data.get('truncated'):
        sys.exit(f'树 {sha} 被截断，判不出内容是否变化，不出包')
    out = []
    for e in data['tree']:
        path = e['path']
        if e['type'] != 'blob' or not any(path == p or path.startswith(p + '/') for p in PACKAGED):
            continue
        out.append(f'{e["mode"]} {e["type"]} {e["sha"]}\t{path}')
    return out


def fingerprint(lines: list[str]) -> str:
    return hashlib.sha256('\n'.join(sorted(lines)).encode()).hexdigest()


def all_artifacts(repo: str) -> list[dict]:
    """全仓产物，新的在前。分页取完：号源要读最新那个，漏页会读到错的。"""
    out, page = [], 1
    while True:
        batch = fetch(f'repos/{repo}/actions/artifacts?per_page=100&page={page}', 'artifacts')
        out += batch
        if len(batch) < 100:
            return out
        page += 1


def main() -> int:
    repo = os.environ['REPO']
    run_number = int(os.environ['RUN_NUMBER'])
    run_id = os.environ['RUN_ID']
    head = os.environ.get('GITHUB_SHA', '')
    today = local_day(datetime.now(TZ).isoformat())

    arts = [a for a in all_artifacts(repo) if a['name'].startswith(ARTIFACT + '-')]
    arts.sort(key=lambda a: (a['created_at'], a['id']), reverse=True)

    # 总序号＝最新产物名里的总序号＋1，不读运行历史。
    # 没有产物则当日号和总序号都从 1 起（§6，2026-12-05 起；旧版退回 run_number 已废）。
    base = None
    for a in arts:
        tag = a['name'][len(ARTIFACT) + 1:]
        if re.fullmatch(SHAPE, tag):
            base = int(tag.rsplit('.', 1)[1])
            break
    total = base + 1 if base is not None else 1

    # 当日号复用：最新产物若与本次「进包内容」相同，就沿用它那天的 yy.m.d 与当日号。
    # 构建前拿不到产物哈希（版本名会写进产物，哈希依赖版本名），所以这里用进包路径的树指纹
    # 代替：它只回答「这一轮会不会产出与最新产物同内容的包」。产物哈希的最终裁决要在上传后拿文件重算，本脚本不做。
    cache: dict[str, list[str]] = {}

    def fp_of(sha: str) -> str:
        if sha not in cache:
            cache[sha] = tree_lines_local(sha) if sha == head else tree_lines_api(repo, sha)
        return fingerprint(cache[sha])

    mine = fp_of(head)

    if arts:
        newest = arts[0]
        tag = newest['name'][len(ARTIFACT) + 1:]
        src = newest.get('workflow_run') or {}
        src_sha = src.get('head_sha')
        same = bool(src_sha) and re.fullmatch(SHAPE, tag) and fp_of(src_sha) == mine
        if same:
            kept = tag.rsplit('.', 1)[0] + f'.{total}'
            print(f'取号：内容同最新产物 {tag}，沿用其 yy.m.d 与当日号，总序号 {total}（最新产物 {base}＋1）→ {kept}')
            write_env(kept, run_number)
            return 0

    # 当日号：今日产物里，与本次同内容的那个沿用它自己的当日号；不同内容则取「今日不同内容数＋1」。
    todays = [a for a in arts if local_day(a['created_at']) == today]
    daily, seen = None, set()
    for a in sorted(todays, key=lambda x: x['created_at']):
        src = a.get('workflow_run') or {}
        if not src.get('head_sha'):
            continue
        fp = fp_of(src['head_sha'])
        seen.add(fp)
        tag = a['name'][len(ARTIFACT) + 1:]
        if fp == mine and re.fullmatch(SHAPE, tag) and daily is None:
            daily = int(tag.split('.')[3])
    if daily is None:
        daily = len(seen) + 1 if arts else 1

    version = f'{today}.{daily}.{total}'
    print(f'取号（§6）：SHA={head} run_id={run_id} run_number={run_number} 产物数={len(arts)} '
          f'最新产物={arts[0]["name"] if arts else "无"} 内容指纹={mine[:12]} '
          f'当日号={daily} 总序号={total}（{"最新产物 " + str(base) + "＋1" if base is not None else "无产物，取 run_number"}）版本={version}')
    write_env(version, run_number)
    return 0

if __name__ == '__main__':
    sys.exit(main())
