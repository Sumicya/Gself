#!/usr/bin/env python3
"""核 APK：入口类、原生库存储方式、ABI、许可全文、图标层、体积与构成（CI 与手机同一份）。

判据只看**编译产物**，不看源码：源文件写对了不等于 aapt2 / R8 编出来还在。

- 入口类 `Lsumicya/gself/XposedMain;` 必须在 dex 里：R8 改名或裁剪后构建仍然成功，
  模块却会静默不加载。
- `lib/arm64-v8a/libdexkit.so` 必须按 ZIP_STORED 存：`LspModuleClassLoader` 从
  `base.apk!/lib/arm64-v8a` 直接 mmap，压过的 .so 会抛 `UnsatisfiedLinkError`（2026-11-07 真机实测）。
  ABI 只许 arm64-v8a（Android 16 设备全是 64 位）。
- `assets/LICENSE` 必须与仓根 `LICENSE` 逐字节相同（GPL-3 §6 要求随包附许可）。
- 图标层：`mipmap-anydpi-v26` 恰 2 份且两层（background/foreground）都在；
  monochrome 已按 2026-12-07 的指令移除，因此反过来核它没残留在 AXML 或 resources.arsc 里。
- 体积预算：APK 700000、dex 250000、原生 400000 字节。

用法：`python3 tools/apkcheck.py [apk]`，默认取 `app/build/outputs/apk/debug/Gself-*.apk`。
"""
import glob
import os
import sys
import zipfile

BUDGET = {'apk': 700_000, 'dex': 250_000, 'native': 400_000}
ENTRY = b'Lsumicya/gself/XposedMain;'
SO = 'lib/arm64-v8a/libdexkit.so'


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

def main() -> int:
    apks = sys.argv[1:] or sorted(glob.glob('app/build/outputs/apk/debug/Gself-*.apk'))
    if len(apks) != 1:
        sys.exit(f'期望恰好 1 个 APK，实际 {len(apks)} 个：{apks}')
    apk = apks[0]
    size = os.path.getsize(apk)
    problems: list[str] = []
    with zipfile.ZipFile(apk) as z:
        infos = {i.filename: i for i in z.infolist()}
        dex = b''.join(z.read(n) for n in infos if n.startswith('classes') and n.endswith('.dex'))
        native = infos[SO].compress_size
        stored = infos[SO].compress_type == zipfile.ZIP_STORED
        abis = sorted({n.split('/')[1] for n in infos if n.startswith('lib/')})
        licensed = z.read('assets/LICENSE') == open('LICENSE', 'rb').read()
        icon = check_icon(z, problems)
        top = sorted(infos.values(), key=lambda i: i.compress_size, reverse=True)[:3]

    if ENTRY not in dex:
        problems.append('dex 里没有入口类 Lsumicya/gself/XposedMain;（R8 改名或裁剪）')
    if not stored:
        problems.append(f'{SO} 是压缩存储，必须 ZIP_STORED')
    if abis != ['arm64-v8a']:
        problems.append(f'lib/ 下的 ABI 是 {abis}，只允许 arm64-v8a')
    if not licensed:
        problems.append('assets/LICENSE 与仓根 LICENSE 不一致')
    for key, got in (('apk', size), ('dex', len(dex)), ('native', native)):
        if got > BUDGET[key]:
            problems.append(f'{key} {got} 字节超出预算 {BUDGET[key]}')

    print(f'{apk}: APK {size}/{BUDGET["apk"]} 字节；dex {len(dex)}/{BUDGET["dex"]}；'
          f'原生 {native}/{BUDGET["native"]}（STORED={stored}）；条目 {len(infos)} 个；'
          f'许可随包 {licensed}；{icon}；前三大 '
          + '、'.join(f'{i.filename}={i.compress_size}' for i in top))
    for line in problems:
        print(f'::error::{line}')
    return 1 if problems else 0


if __name__ == '__main__':
    sys.exit(main())
