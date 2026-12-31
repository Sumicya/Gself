#!/usr/bin/env python3
"""核 APK：入口类、原生库存储方式、ABI、许可全文、图标层、体积与构成（CI 与手机同一份）。

判据只看**编译产物**，不看源码：源文件写对了不等于 aapt2 / R8 编出来还在。

- 入口类 `Lsumicya/gself/XposedMain;` 必须在 dex 里：R8 改名或裁剪后构建仍然成功，
  模块却会静默不加载。
- 当前方案不随包原生库；检查仍保留 `lib/` 的 ZIP_STORED 与 ABI 断言，供未来加回时使用。若存在，必须按 ZIP_STORED 存：`LspModuleClassLoader` 从
  `base.apk!/lib/arm64-v8a` 直接 mmap，压过的 .so 会抛 `UnsatisfiedLinkError`（2026-11-07 真机实测）。
  ABI 只许 arm64-v8a（Android 16 设备全是 64 位）。
- `assets/LICENSE` 必须与仓根 `LICENSE` 逐字节相同（GPL-3 §6 要求随包附许可）。
- 图标层：`mipmap-anydpi-v26` 恰 2 份且两层（background/foreground）都在；
  monochrome 已按 2026-12-07 的指令移除，因此反过来核它没残留在 AXML 或 resources.arsc 里。
- Xposed 元数据三件套必须在包内：java_init.list、module.prop、scope.list。
- 体积预算：APK 150000、dex 100000、原生 0 字节（纯 Kotlin 方案；加回原生库须同时上调预算并说明）。

用法：`python3 tools/apkcheck.py [apk]` 核发行包；`--dev` 核本地 app-debug.apk。
"""
import argparse
import glob
import os
import struct
import sys
import zipfile

if __package__:
    from .version_source import NAME_RE
else:
    from version_source import NAME_RE

BUDGET = {'apk': 150_000, 'dex': 100_000, 'native': 0}
ENTRY = b'Lsumicya/gself/XposedMain;'


def has(blob: bytes, s: str) -> bool:
    return s.encode('utf-8') in blob or s.encode('utf-16-le') in blob


def check_icon(z: zipfile.ZipFile, problems: list[str]) -> str:
    """核验 APK 内实际保留的自适应图标，不依赖 R8 是否重命名资源文件。"""
    names = z.namelist()
    xml_entries = sorted(n for n in names if n.startswith('res/') and n.endswith('.xml'))
    adaptive = [
        n for n in xml_entries
        if has(z.read(n), 'adaptive-icon')
        and has(z.read(n), 'background')
        and has(z.read(n), 'foreground')
    ]
    layers = {
        n: (has(z.read(n), 'background'), has(z.read(n), 'foreground'))
        for n in adaptive
    }
    arsc = z.read('resources.arsc') if 'resources.arsc' in names else b''
    manifest = z.read('AndroidManifest.xml') if 'AndroidManifest.xml' in names else b''
    launcher_refs = has(arsc, 'ic_launcher') and has(arsc, 'ic_launcher_round')
    mono_in_xml = [n for n in xml_entries if has(z.read(n), 'monochrome')]
    mono_in_arsc = has(arsc, 'ic_launcher_monochrome')
    if len(adaptive) != 2:
        problems.append(
            f'APK 应保留 2 份完整自适应图标，实际 {len(adaptive)}: {adaptive}；'
            f'res/ 条目：{xml_entries}'
        )
    if not launcher_refs:
        problems.append('resources.arsc 未同时保留 ic_launcher 与 ic_launcher_round')
    if not has(manifest, 'icon') or not has(manifest, 'roundIcon'):
        problems.append('AndroidManifest.xml 缺 icon 或 roundIcon 属性')
    if mono_in_xml:
        problems.append(f'monochrome 层已声明移除，但编译 XML 里仍有：{mono_in_xml}')
    if mono_in_arsc:
        problems.append('monochrome 源文件已删，resources.arsc 仍登记 ic_launcher_monochrome')
    return (
        f'自适应图标 {len(adaptive)} 份／两层齐={all(all(v) for v in layers.values())}'
        f'／资源名齐={launcher_refs}／monochrome XML 残留={len(mono_in_xml)}、arsc={mono_in_arsc}'
    )

def manifest_versions(blob: bytes) -> tuple[str, int]:
    """从 APK 的二进制 AndroidManifest.xml 读取实际 versionName/versionCode。"""
    if len(blob) < 8 or struct.unpack_from('<H', blob, 0)[0] != 0x0003:
        raise ValueError('不是 Android 二进制 XML')

    strings: list[str] = []
    cursor = 8

    def length8(offset: int) -> tuple[int, int]:
        first = blob[offset]
        if first & 0x80:
            return ((first & 0x7f) << 8) | blob[offset + 1], 2
        return first, 1

    def length16(offset: int) -> tuple[int, int]:
        first = struct.unpack_from('<H', blob, offset)[0]
        if first & 0x8000:
            second = struct.unpack_from('<H', blob, offset + 2)[0]
            return ((first & 0x7fff) << 16) | second, 4
        return first, 2

    while cursor + 8 <= len(blob):
        chunk_type, header_size, chunk_size = struct.unpack_from('<HHI', blob, cursor)
        if header_size < 8 or chunk_size < header_size or cursor + chunk_size > len(blob):
            raise ValueError(f'损坏的 XML chunk：offset={cursor} size={chunk_size}')

        if chunk_type == 0x0001:
            string_count, style_count, flags, strings_start, _ = struct.unpack_from(
                '<IIIII', blob, cursor + 8
            )
            offsets_start = cursor + header_size
            utf8 = bool(flags & 0x100)
            data_start = cursor + strings_start
            strings = []
            for index in range(string_count):
                offset = struct.unpack_from('<I', blob, offsets_start + index * 4)[0]
                position = data_start + offset
                if utf8:
                    _, consumed = length8(position)
                    position += consumed
                    byte_length, consumed = length8(position)
                    position += consumed
                    end = position + byte_length
                    if end > cursor + chunk_size:
                        raise ValueError('UTF-8 string 超出 string pool')
                    strings.append(blob[position:end].decode('utf-8'))
                else:
                    char_length, consumed = length16(position)
                    position += consumed
                    end = position + char_length * 2
                    if end > cursor + chunk_size:
                        raise ValueError('UTF-16 string 超出 string pool')
                    strings.append(blob[position:end].decode('utf-16le'))

        elif chunk_type == 0x0102:
            if not strings:
                raise ValueError('manifest start element 出现在 string pool 之前')
            name_index = struct.unpack_from('<I', blob, cursor + 20)[0]
            if name_index != 0xffffffff and strings[name_index] == 'manifest':
                attribute_start, attribute_size, attribute_count = struct.unpack_from(
                    '<HHH', blob, cursor + 24
                )
                if attribute_size < 20:
                    raise ValueError(f'非法 manifest attribute size：{attribute_size}')
                attributes = cursor + 16 + attribute_start
                values: dict[str, object] = {}
                for index in range(attribute_count):
                    offset = attributes + index * attribute_size
                    _, attribute_name, raw_value = struct.unpack_from('<III', blob, offset)
                    value_size, _, data_type, data = struct.unpack_from('<HBBI', blob, offset + 12)
                    if value_size < 8:
                        raise ValueError('非法 typed value')
                    name = strings[attribute_name]
                    if data_type == 0x03:
                        value: object = strings[data]
                    elif data_type in (0x10, 0x11):
                        value = data
                    elif raw_value != 0xffffffff:
                        value = strings[raw_value]
                    else:
                        value = data
                    values[name] = value
                version_name = values.get('versionName')
                version_code = values.get('versionCode')
                if not isinstance(version_name, str) or not isinstance(version_code, int):
                    raise ValueError('manifest 缺少可解析的 versionName/versionCode')
                return version_name, version_code

        cursor += chunk_size

    raise ValueError('AndroidManifest.xml 中没有 manifest start element')


def check_version_metadata(blob: bytes, problems: list[str], *, dev: bool = False) -> str:
    """默认只认五段版本，显式指定开发模式时只认 Gradle 的 dev-<versionCode>。"""
    try:
        version_name, version_code = manifest_versions(blob)
    except (ValueError, IndexError, struct.error, UnicodeDecodeError) as exc:
        problems.append(f'无法读取 APK 版本元数据：{exc}')
        return '版本元数据未验证'

    match = NAME_RE.fullmatch(f'Gself-{version_name}')
    if dev:
        if version_code < 1 or version_name != f'dev-{version_code}':
            problems.append(f'本地开发包应为 dev-{version_code}，实际 {version_name}')
    elif not match:
        problems.append(f'APK versionName 不符合五段格式：{version_name}')
    elif int(match.group(5)) != version_code:
        problems.append(
            f'APK versionName 第五段 {match.group(5)} 与 versionCode {version_code} 不一致'
        )

    expected_name = os.environ.get('VERSION_NAME')
    expected_code = os.environ.get('VERSION_CODE')
    if expected_name and version_name != expected_name:
        problems.append(f'APK versionName={version_name}，CI VERSION_NAME={expected_name}')
    if expected_code and str(version_code) != expected_code:
        problems.append(f'APK versionCode={version_code}，CI VERSION_CODE={expected_code}')

    return f'版本 versionName={version_name} versionCode={version_code}'


def check_xposed(z: zipfile.ZipFile, problems: list[str]) -> None:
    expected = {
        'java_init.list': {'sumicya.gself.XposedMain'},
        'scope.list': {'system', 'com.google.android.gms'},
        'module.prop': {'minApiVersion=101', 'targetApiVersion=102', 'staticScope=false', 'exceptionMode=protective'},
    }
    for filename, values in expected.items():
        path = f'META-INF/xposed/{filename}'
        if path not in z.namelist():
            problems.append(f'APK 缺 {path}')
            continue
        lines = [line.strip() for line in z.read(path).decode().splitlines()
                 if line.strip() and not line.lstrip().startswith('#')]
        if set(lines) != values or len(lines) != len(values):
            problems.append(f'{path} 有效配置不匹配：期望 {sorted(values)}，实际 {lines}')


def main() -> int:
    parser = argparse.ArgumentParser(description='检查 Gself APK 结构与版本')
    parser.add_argument('--dev', action='store_true', help='只检查本地开发包')
    parser.add_argument('apk', nargs='?')
    args = parser.parse_args()
    if args.dev and os.getenv('GITHUB_ACTIONS'):
        parser.error('GitHub Actions 必须使用发行包检查')
    pattern = 'app-debug.apk' if args.dev else 'Gself-*.apk'
    apks = [args.apk] if args.apk else sorted(glob.glob(f'app/build/outputs/apk/debug/{pattern}'))
    if len(apks) != 1:
        sys.exit(f'期望恰好 1 个 APK，实际 {len(apks)} 个：{apks}')
    apk = apks[0]
    size = os.path.getsize(apk)
    problems: list[str] = []
    with zipfile.ZipFile(apk) as z:
        infos = {i.filename: i for i in z.infolist()}
        if len(infos) != len(z.infolist()):
            problems.append('APK 包含重复的 ZIP 条目')
        if 'META-INF/version-control-info.textproto' in infos:
            problems.append('APK 含 AGP Git revision 元数据，导致去号摘要随提交 SHA 变化')
        dex = b''.join(z.read(n) for n in infos if n.startswith('classes') and n.endswith('.dex'))
        libs = [i for i in infos.values() if i.filename.startswith('lib/')]
        native = sum(i.compress_size for i in libs)
        stored = all(i.compress_type == zipfile.ZIP_STORED for i in libs)
        abis = sorted({n.split('/')[1] for n in infos if n.startswith('lib/')})
        licensed = 'assets/LICENSE' in infos and z.read('assets/LICENSE') == open('LICENSE', 'rb').read()
        check_xposed(z, problems)
        icon = check_icon(z, problems)
        version = check_version_metadata(z.read('AndroidManifest.xml'), problems, dev=args.dev)
        top = sorted(infos.values(), key=lambda i: i.compress_size, reverse=True)[:3]

    if ENTRY not in dex:
        problems.append('dex 里没有入口类 Lsumicya/gself/XposedMain;（R8 改名或裁剪）')
    if libs and not stored:
        problems.append('原生库是压缩存储，必须 ZIP_STORED')
    if abis not in ([], ['arm64-v8a']):
        problems.append(f'lib/ 下的 ABI 是 {abis}，只允许 arm64-v8a')
    if not licensed:
        problems.append('assets/LICENSE 与仓根 LICENSE 不一致')
    for key, got in (('apk', size), ('dex', len(dex)), ('native', native)):
        if got > BUDGET[key]:
            problems.append(f'{key} {got} 字节超出预算 {BUDGET[key]}')

    print(f'{apk}: APK {size}/{BUDGET["apk"]} 字节；dex {len(dex)}/{BUDGET["dex"]}；'
          f'原生 {native}/{BUDGET["native"]}（STORED={stored}）；条目 {len(infos)} 个；'
          f'许可随包 {licensed}；{icon}；{version}；前三大 '
          + '、'.join(f'{i.filename}={i.compress_size}' for i in top))
    for line in problems:
        print(f'::error::{line}')
    return 1 if problems else 0


if __name__ == '__main__':
    sys.exit(main())
