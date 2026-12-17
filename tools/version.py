#!/usr/bin/env python3
"""算版本号并写进 GITHUB_ENV：五段 `yy.m.d.当日号.总序号`。

第四段当日号由去版本号后的产物内容决定：内容相同复用原日期和当日号，不同内容才增加当日号。
第五段总序号固定等于 GitHub Actions `run_number`；`VERSION_CODE` 与第五段使用同一个值。
失败运行会留下编号空档，不回填、不重排；同一 run 重跑沿用原编号。

纯文档、纯 `tools/`、纯 `.github/` 的改动不进包，去号内容不变，因而不增加当日号。
构建前无法取得最终 APK SHA-256（versionName 本身写入 APK），因此用进包文件树指纹代理判定内容；
产物上传后仍须对 APK 文件本身执行 sha256sum，作为实际产物身份和审计依据。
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


def compose_version(prefix: str, run_number: int) -> str:
    """将内容日期/当日号前缀与唯一 CI run_number 组合成五段版本名。"""
    if run_number < 1:
        raise ValueError(f'无效 GitHub Actions run_number：{run_number}')
    version = f'{prefix}.{run_number}'
    if not re.fullmatch(SHAPE, version):
        raise ValueError(f'版本不合五段不补零口径：{version}')
    return version


def write_env(version: str, run_number: int) -> None:
    if not re.fullmatch(SHAPE, version):
        sys.exit(f'版本不合五段不补零口径：{version}')
    if int(version.rsplit('.', 1)[1]) != run_number:
        sys.exit(f'版本第五段必须等于 run_number={run_number}：{version}')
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
    if run_number < 1:
        sys.exit(f'无效 GitHub Actions run_number：{run_number}')
    run_id = os.environ['RUN_ID']
    head = os.environ.get('GITHUB_SHA', '')
    today = local_day(datetime.now(TZ).isoformat())

    arts = [a for a in all_artifacts(repo) if a['name'].startswith(ARTIFACT + '-')]
    arts.sort(key=lambda a: (a['created_at'], a['id']), reverse=True)

    # 第五段总序号直接绑定当前 workflow run_number；不从历史产物名推导。
    # 历史产物只用于判定第四段当日号是否可复用。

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
            kept = compose_version(tag.rsplit('.', 1)[0], run_number)
            print(f'取号：内容同最新产物 {tag}，沿用其日期和当日号；第五段绑定 run_number={run_number} → {kept}')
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

    version = compose_version(f'{today}.{daily}', run_number)
    print(f'取号（§6）：SHA={head} run_id={run_id} run_number={run_number} 产物数={len(arts)} '
          f'最新产物={arts[0]["name"] if arts else "无"} 内容指纹={mine[:12]} '
          f'当日号={daily} 总序号={run_number} 版本={version}')
    write_env(version, run_number)
    return 0

if __name__ == '__main__':
    sys.exit(main())
