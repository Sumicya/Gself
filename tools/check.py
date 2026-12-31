#!/usr/bin/env python3
"""把仓库规范中可机器验证的硬项收敛为一个入口。

判据依据 Sumicya/selfs GLOBAL.md 当前适用条款；版本号不写死在脚本中。

- 工作流（附录 B）：文件名、注释、顶层 env、并发、清理、中文名称、产物字段与固定版 uses。
- 对外动作（§7）：禁止的工作流动作，以及仓库 Release/tag 必须为零。
- 脚本位置（§5）：禁止 scripts/、ci/，app/ 与 .github/ 下不得放 Python 脚本。
- 文档（§8）：README 四节、禁用话术与盲区清单存在。
- 读证（§2）：附录 A 上游按需读取，不要求每轮齐读，所以不设齐读门禁。
- 号源（§6）：构建后去掉注入版本号，对产物内容执行 sha256sum；与最新有效产物相同才跳过上传。

工作流使用 PyYAML BaseLoader，所有标量按字符串读取，避免 YAML 1.1 把 `on` 解析成布尔键。
缺少 PyYAML 时退出 2，不把未验证当成通过。

用法：`python3 tools/check.py`；`--local` 跳过远端查询；`--self-check` 只跑解析断言。
"""
import argparse
import json
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path
from typing import Any
from urllib.request import Request, urlopen

try:
    import yaml
except ImportError:  # 缺依赖 ≠ 通过
    print('::error::缺 PyYAML，规范自检未验证（pip install pyyaml）')
    sys.exit(2)

ROOT = Path(__file__).resolve().parents[1]
BUILD = ROOT / '.github/workflows/build.yml'
WORKFLOWS = sorted(path for path in BUILD.parent.glob('*') if path.suffix in ('.yml', '.yaml'))
PROBLEMS: list[str] = []
FORBIDDEN = (
    'gh release', 'action-gh-release', 'push --tags', '[skip ci]',
    'git push -f', 'git push --force',
)
README_SECTIONS = ('## 是什么', '## 从哪下', '## 怎么装', '## 怎么删')


def fail(rule: str, message: str) -> None:
    """记录并输出一条 GitHub Actions 注解。"""
    PROBLEMS.append(f'{rule} {message}')
    print(f'::error::{rule} {message}')


def has_cjk(text: str) -> bool:
    return any('\u4e00' <= char <= '\u9fff' for char in text)


def valid_group(group: Any, repo: str) -> bool:
    """并发组必须是 `<仓>-<用途>`，不接受只有仓名前缀的空用途。"""
    return isinstance(group, str) and group.startswith(repo + '-') and bool(group[len(repo) + 1:].strip())


def invokes_cleanup(run_text: str) -> bool:
    """本仓清理步骤直接执行脚本；注释、echo 和其他命令的参数不计。"""
    return bool(re.search(r'^[ \t]*(?:python3[ \t]+)?(?:\./)?tools/cleanup\.py(?:$|[ \t])', run_text, re.M))


def pinned_action(uses: Any) -> bool:
    """本地 action 可用相对路径；外部 action 固定到完整提交。"""
    return isinstance(uses, str) and (uses.startswith('./') or bool(re.fullmatch(r'[^@\s]+@[0-9a-fA-F]{40}', uses)))


def yaml_mapping(path: Path) -> dict[str, Any] | None:
    """读取真正的 YAML 映射；解析失败时报告并跳过后续结构检查。"""
    try:
        document = yaml.load(path.read_text(encoding='utf-8'), Loader=yaml.BaseLoader)
    except yaml.YAMLError as exc:
        detail = str(exc).splitlines()[0] if str(exc) else type(exc).__name__
        fail('附录 B', f'{path.name} YAML 解析失败（{detail}），该文件未验证')
        return None
    if not isinstance(document, dict):
        kind = type(document).__name__
        fail('附录 B', f'{path.name} 顶层不是映射（{kind}），该文件未验证')
        return None
    return document


def check_workflow_header(path: Path, document: dict[str, Any], names: dict[Any, list[str]]) -> None:
    """校验工作流文件名、唯一名称、开头说明与顶层 env。"""
    raw = path.read_text(encoding='utf-8')
    first_line = next((line for line in raw.splitlines() if line.strip()), '')
    if not first_line.startswith('#'):
        fail('附录 B', f'{path.name} 开头缺注释（须写触发和产出）')

    name = document.get('name')
    if isinstance(name, str):
        names.setdefault(name, []).append(path.name)
    if name != path.stem:
        fail('附录 B', f'{path.name} 的 name={name!r} 与文件名不一致')

    env = document.get('env') or {}
    if not isinstance(env, dict):
        fail('附录 B', f'{path.name} 顶层 env 不是映射，该文件未验证')
        return
    if env.get('SEGMENTS') != '5':
        fail('附录 B', f'{path.name} 顶层 env 的 SEGMENTS 不是 5，是 {env.get("SEGMENTS")!r}')
    if str(env.get('CLEANUP_APPLY', '')).lower() != 'true':
        fail('附录 B', f'{path.name} 顶层 env 的 CLEANUP_APPLY 不是 true，是 {env.get("CLEANUP_APPLY")!r}')


def check_artifact_step(path: Path, job_name: str, index: int, step: dict[str, Any]) -> bool:
    """校验一个 artifact 上传步骤；返回它是否为上传步骤。"""
    uses = step.get('uses')
    if not isinstance(uses, str) or uses.partition('@')[0] != 'actions/upload-artifact':
        return False

    options = step.get('with') or {}
    if not isinstance(options, dict):
        fail('附录 B', f'{path.name} 的产物步骤 with 不是映射')
        return True
    if step.get('if') != "env.GSELF_UPLOAD == 'true'":
        fail('附录 B', f'{path.name} 的产物上传步骤必须受 GSELF_UPLOAD 条件控制')
    for key in ('retention-days', 'if-no-files-found', 'overwrite'):
        if key not in options:
            fail('附录 B', f'{path.name} 的产物步骤缺 {key}')
    if str(options.get('retention-days', '')).strip() != '5':
        fail('附录 B', f'{path.name} 的 retention-days 不是 5')
    if str(options.get('if-no-files-found', '')).lower() != 'error':
        fail('附录 B', f'{path.name} 的 if-no-files-found 不是 error')
    if str(options.get('overwrite', '')).lower() != 'true':
        fail('附录 B', f'{path.name} 的 overwrite 不是 true')
    return True


def check_job(path: Path, job_name: str, job: Any, repo: str) -> tuple[bool, Any, Any, int]:
    """校验单个 job，返回清理标记、清理组、普通 job 组和上传步骤数。"""
    if not isinstance(job, dict):
        fail('附录 B', f'{path.name} 的 job {job_name} 不是映射，该 job 未验证')
        return False, None, None, 0

    display_name = job.get('name')
    if not isinstance(display_name, str) or not has_cjk(display_name):
        fail('附录 B', f'{path.name} 的 job {job_name} 缺中文 name')

    concurrency = job.get('concurrency') or {}
    group = concurrency.get('group') if isinstance(concurrency, dict) else None
    if not valid_group(group, repo):
        fail('附录 B', f'{path.name} 的 job {job_name} 并发组 {group!r} 不符合 {repo}-<用途>')
    if not isinstance(concurrency, dict) or str(concurrency.get('cancel-in-progress', '')).lower() != 'false':
        fail('附录 B', f'{path.name} 的 job {job_name} 缺 cancel-in-progress: false')

    steps = job.get('steps') or []
    if not isinstance(steps, list):
        fail('附录 B', f'{path.name} 的 job {job_name} 的 steps 不是序列，该 job 未验证')
        return False, None, group, 0

    cleanup = any(invokes_cleanup(str(step.get('run', ''))) for step in steps if isinstance(step, dict))
    if cleanup and display_name != '清理':
        fail('附录 B', f'{path.name} 清理 job 的 name 必须为「清理」')
    if cleanup and job.get('if') != 'always()':
        fail('附录 B', f'{path.name} 的清理 job {job_name} 缺 if: always()')
    if job_name == 'build' and not str(display_name).startswith('构建'):
        fail('附录 B', f'{path.name} 构建 job 的 name 必须以「构建」开头')

    if job_name == 'build':
        commands = {line.strip() for step in steps if isinstance(step, dict)
                    for line in str(step.get('run', '')).splitlines()}
        for command in ('python3 tools/check.py', 'python3 tools/deadcode.py', 'python3 tools/apkcheck.py',
                        'python3 -m unittest discover -s tools -v'):
            if command not in commands:
                fail('§5', f'{path.name} 构建步骤缺完整检查：{command}')
        summaries = [step for step in steps if isinstance(step, dict)
                     and step.get('name') == '失败摘要（结论／命令／摘录）']
        if len(summaries) != 1:
            fail('附录 B', f'{path.name} 构建 job 必须恰有一个三行失败摘要，实际 {len(summaries)} 个')
        else:
            summary = str(summaries[0].get('run', ''))
            for label in ('结论：', '命令：', '摘录：'):
                if summary.count(label) != 1:
                    fail('附录 B', f'{path.name} 失败摘要必须且只包含一行 {label}')
            for required in ('$GITHUB_STEP_SUMMARY', 'tail -n 12', '- 结论：', '- 命令：`%s`', '- 摘录：', '```text'):
                if required not in summary:
                    fail('附录 B', f'{path.name} 失败摘要缺少日志摘要契约：{required}')
            for step in steps:
                if not isinstance(step, dict) or step is summaries[0] or not step.get('run'):
                    continue
                run = str(step['run'])
                if '$BASH_COMMAND' not in run or 'tee "$RUNNER_TEMP/' not in run:
                    fail('附录 B', f'{path.name} 的构建 shell 步骤 {step.get("name")!r} 未记录真实失败命令并保存日志')

    upload_count = 0
    for index, step in enumerate(steps, start=1):
        if not isinstance(step, dict):
            fail('附录 B', f'{path.name} 的 job {job_name} 第 {index} 步不是映射')
            continue

        step_name = step.get('name')
        if not isinstance(step_name, str) or not has_cjk(step_name):
            fail('附录 B', f'{path.name} 的 job {job_name} 第 {index} 步缺中文 name')

        uses = step.get('uses')
        if uses and not pinned_action(uses):
            fail('附录 B', f'{path.name} 的 job {job_name} 第 {index} 步 uses 未固定版本：{uses!r}')
        if check_artifact_step(path, job_name, index, step):
            upload_count += 1

    return cleanup, group if cleanup else None, None if cleanup else group, upload_count


def check_workflow(path: Path, names: dict[Any, list[str]], repo: str) -> None:
    document = yaml_mapping(path)
    if document is None:
        return
    check_workflow_header(path, document, names)

    concurrency = document.get('concurrency') or {}
    if (not isinstance(concurrency, dict)
            or concurrency.get('group') != f'{repo}-workflow'
            or str(concurrency.get('cancel-in-progress', '')).lower() != 'false'):
        fail('附录 B', f'{path.name} 顶层缺少完整 workflow 并发锁（{repo}-workflow）')

    jobs = document.get('jobs') or {}
    if not isinstance(jobs, dict):
        fail('附录 B', f'{path.name} 的 jobs 不是映射，该文件未验证')
        return

    cleanup_groups: list[Any] = []
    ordinary_groups: list[Any] = []
    uploads = 0
    if 'build' not in jobs:
        fail('附录 B', f'{path.name} 缺 build job')
    for job_name, job in jobs.items():
        cleanup, cleanup_group, ordinary_group, count = check_job(path, job_name, job, repo)
        if cleanup:
            cleanup_groups.append(cleanup_group)
        if ordinary_group is not None:
            ordinary_groups.append(ordinary_group)
        uploads += count

    if not cleanup_groups:
        fail('附录 B', f'{path.name} 没有明确调用 tools/cleanup.py 的清理 job')
    if uploads != 1:
        fail('附录 B', f'{path.name} 应有一个 actions/upload-artifact 产物步骤，实际 {uploads} 个')
    if cleanup_groups and ordinary_groups:
        if any(group != ordinary_groups[0] for group in cleanup_groups):
            fail('附录 B', f'{path.name} 清理 job 与构建 job 不在同一并发组：清理={cleanup_groups}，构建={ordinary_groups}')

    for value in strings(document):
        for forbidden in FORBIDDEN:
            if forbidden in value:
                fail('§7', f'{path.name} 出现禁用的对外动作 {forbidden!r}')


def strings(node: Any):
    """递归产生映射键、值与序列中的所有字符串；注释不会进入解析树。"""
    if isinstance(node, dict):
        for key, value in node.items():
            yield str(key)
            yield from strings(value)
    elif isinstance(node, list):
        for value in node:
            yield from strings(value)
    elif isinstance(node, str):
        yield node


def line_count_contract() -> None:
    """行数基线必须是 push 前提交或手动触发时的父提交，不能比较当前 main 与自身。"""
    source = BUILD.read_text(encoding='utf-8')
    if 'PUSH_BASE_SHA: ${{ github.event.before }}' not in source:
        fail('附录 B', '行数统计未读取 push 前提交')
    if 'git rev-parse HEAD^' not in source:
        fail('附录 B', '手动触发缺少父提交基线')
    if 'origin/main' in source:
        fail('附录 B', '行数统计错误地把当前 origin/main 当作重构前基线')
    for command in ('git ls-tree -rz --name-only "$base"', 'git ls-files -z'):
        if f'{command} -- app/src/main/kotlin app/src/test/kotlin' not in source:
            fail('附录 B', f'行数统计未覆盖两版全部 Kotlin 包：{command}')


def workflow(repo: str) -> None:
    if WORKFLOWS != [BUILD]:
        fail('§6', f'构建入口应只有 build.yml，实际 {[path.name for path in WORKFLOWS]}')
    names: dict[Any, list[str]] = {}
    for path in WORKFLOWS:
        check_workflow(path, names, repo)
    for name, files in names.items():
        if len(files) > 1:
            fail('附录 B', f'工作流 name {name!r} 重复：{files}')


def scripts() -> None:
    for forbidden_dir in ('scripts', 'ci'):
        if (ROOT / forbidden_dir).exists():
            fail('§5', f'出现了禁用目录 {forbidden_dir}/')
    for subdir in ('app', '.github'):
        for path in (ROOT / subdir).rglob('*.py'):
            fail('§5', f'{path.relative_to(ROOT)} 在 {subdir}/ 下，脚本只许放 tools/')


def docs() -> None:
    readme = (ROOT / 'README.md').read_text(encoding='utf-8')
    lines = readme.splitlines()
    headings = [line.strip() for line in lines if line.startswith('## ')]
    if not lines or lines[:3] != ['# Gself', '', '## 是什么']:
        fail('§8', 'README 首行必须是 # Gself，空一行后直接进入 ## 是什么')
    if len(lines) > 30:
        fail('§8', f'README 超过 30 行，实际 {len(lines)} 行')
    if headings != list(README_SECTIONS):
        fail('§8', f'README 二级标题及顺序必须恰为 {README_SECTIONS}，实际 {headings}')
    if not lines or lines[-1] != '规范：https://github.com/Sumicya/selfs/blob/main/GLOBAL.md':
        fail('§8', 'README 末行必须逐字为统一规范指针')

    forbidden_ranges = ((0x2300, 0x23FF), (0x2600, 0x27FF), (0x1F000, 0x1FAFF))
    for path in (*WORKFLOWS, *(ROOT / 'tools').glob('*.py')):
        content = path.read_text(encoding='utf-8')
        if any(any(start <= ord(char) <= end for start, end in forbidden_ranges) for char in content):
            fail('附录 B', f'{path.relative_to(ROOT)} 日志源码含 emoji 或禁用符号')

    # CHANGELOG 存历史，禁用词只检查面向用户的 README 与工作流。
    for path in (ROOT / 'README.md', *WORKFLOWS):
        content = path.read_text(encoding='utf-8')
        for forbidden in ('TODO', '仅供学习交流', '禁止商用'):
            if forbidden in content:
                fail('§8', f'{path.name} 出现禁用词 {forbidden!r}')
    if 'TODO' in (ROOT / 'CHANGELOG.md').read_text(encoding='utf-8'):
        fail('§8', 'CHANGELOG.md 出现禁用词 TODO')
    if not (ROOT / 'tools/blindspots.json').is_file():
        fail('§5/附录 C', '缺 tools/blindspots.json')


def repo_slug() -> str:
    """CI 以 GitHub 上下文为准；本地只认 GitHub origin，源码压缩包可能没有 Git。"""
    if repo := os.environ.get('GITHUB_REPOSITORY'):
        return repo
    if not (ROOT / '.git').exists() or not shutil.which('git'):
        return ''
    result = subprocess.run(
        ['git', '-C', str(ROOT), 'remote', 'get-url', 'origin'],
        capture_output=True, text=True,
    )
    if result.returncode:
        return ''
    match = re.fullmatch(r'(?:https://github\.com/|(?:ssh://)?git@github\.com[:/])([\w.-]+/[\w.-]+?)(?:\.git)?/?',
                         result.stdout.strip(), re.I)
    return match.group(1) if match else ''


def releases(repo: str) -> None:
    if not re.fullmatch(r'[\w.-]+/[\w.-]+', repo):
        fail('§7', '取不到仓名（git remote origin 缺失），Release 与 tag 未验证')
        return
    # 无登录的本地环境可以读公开仓库。已选定的查询方式失败时直接报错。
    use_gh = any(os.getenv(key) for key in ('GITHUB_ACTIONS', 'GH_TOKEN', 'GITHUB_TOKEN'))
    if not use_gh and shutil.which('gh'):
        try:
            status = subprocess.run(['gh', 'auth', 'status', '-h', 'github.com'], capture_output=True, timeout=20)
        except (OSError, subprocess.SubprocessError) as exc:
            fail('§7', f'无法确认 gh 登录状态：{exc}')
            return
        use_gh = status.returncode == 0
    if not use_gh:
        print(f'{repo}：匿名查询公开 Release 与 tag')
    for kind, endpoint in (('Release', 'releases'), ('tag', 'tags')):
        path = f'repos/{repo}/{endpoint}?per_page=1'
        try:
            if use_gh:
                result = subprocess.run(['gh', 'api', '--hostname', 'github.com', path], capture_output=True,
                                        text=True, timeout=20, check=True)
                rows = json.loads(result.stdout)
            else:
                request = Request(f'https://api.github.com/{path}', headers={'User-Agent': 'Gself-check'})
                with urlopen(request, timeout=20) as response:
                    rows = json.load(response)
            if not isinstance(rows, list):
                raise ValueError('响应不是列表')
            if rows:
                fail('§7', f'{repo} 存在 {kind}，§7 不许发版、不许打 tag')
        except (OSError, ValueError, subprocess.SubprocessError) as exc:
            fail('§7', f'{repo} 查询 {endpoint} 失败，{kind} 未验证：{exc}')


def self_check() -> None:
    """锁住 YAML 标量、清理命令、并发组和 action ref 的解析边界。"""
    sample = (
        "name: build\nenv:\n  SEGMENTS: '5'\n  CLEANUP_APPLY: 'true'\n"
        'jobs:\n  b:\n    concurrency:\n      group: x-b\n'
        '      cancel-in-progress: false\n    steps:\n      - run: |\n          a: b\n          c\n'
    )
    document = yaml.load(sample, Loader=yaml.BaseLoader)
    assert document['name'] == 'build', document
    assert document['env']['CLEANUP_APPLY'] == 'true'
    assert document['jobs']['b']['concurrency']['cancel-in-progress'] == 'false'
    assert document['jobs']['b']['steps'][0]['run'].startswith('a: b')
    assert valid_group('gself-build', 'gself')
    assert not valid_group('gself-', 'gself')
    assert invokes_cleanup('python3 tools/cleanup.py')
    assert not invokes_cleanup('echo tools/cleanup.py')
    assert not invokes_cleanup('# python3 tools/cleanup.py')
    assert pinned_action('actions/checkout@' + 'a' * 40)
    assert not pinned_action('actions/checkout@main')
    assert not pinned_action('actions/checkout')


def version_contract() -> None:
    """去号 APK 内容决定是否上传；总序号与 versionCode 绑定同一 run_number。"""
    source_path = ROOT / 'tools/version_source.py'
    source = source_path.read_text(encoding='utf-8')
    for required in (
        "NAME_RE = re.compile(r'^Gself-",
        "if cmd == 'digest':",
        "elif cmd == 'candidate':",
        "elif cmd == 'settle':",
        "GSELF_UPLOAD",
        "GITHUB_RUN_NUMBER",
        "previous_apk(repo, rid)",
        "de_numbered_digest(apk)",
        'def sha256sum(content: bytes)',
        "subprocess.run(['sha256sum'], input=content, capture_output=True)",
        'int(parts[-1]) == run_number',
    ):
        if required not in source:
            fail('§6', f'tools/version_source.py 号源契约缺失：{required}')
    if (ROOT / 'tools/version.py').exists():
        fail('§6', '旧 tools/version.py 仍存在，源码树指纹版本入口未移除')
    gradle = (ROOT / 'app/build.gradle.kts').read_text(encoding='utf-8')
    if 'vcsInfo {' not in gradle or 'include = false' not in gradle:
        fail('§6', 'Gradle 未通过 VcsInfo.include=false 禁用随提交 SHA 变化的 APK 元数据')
    workflow = BUILD.read_text(encoding='utf-8')
    for required in (
        'python3 tools/version_source.py candidate',
        'python3 tools/version_source.py digest',
        'python3 tools/version_source.py settle',
        "if: env.GSELF_UPLOAD == 'true'",
    ):
        if required not in workflow:
            fail('§6', f'工作流号源/上传契约缺失：{required}')


def main() -> int:
    parser = argparse.ArgumentParser(description='核对 Gself 工作流、文档与版本规则')
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument('--self-check', action='store_true', help='只运行解析断言')
    mode.add_argument('--local', action='store_true', help='只查本地文件，不查询 GitHub')
    args = parser.parse_args()
    self_check()
    if args.self_check:
        print('自检：YAML 解析与附录 B 校验断言通过')
        return 0

    slug = repo_slug()
    workflow(slug.rsplit('/', 1)[-1].lower() if slug else 'gself')
    if BUILD.is_file():
        line_count_contract()
        version_contract()
    scripts()
    docs()
    if args.local:
        print('仅本地检查：未查询 GitHub Release 与 tag')
    else:
        releases(slug)
    tool_count = sum(path.is_file() for path in (ROOT / 'tools').iterdir())
    print(f'自检：工作流 {len(WORKFLOWS)} 个、工具 {tool_count} 个；问题 {len(PROBLEMS)} 处')
    return 1 if PROBLEMS else 0


if __name__ == '__main__':
    sys.exit(main())
