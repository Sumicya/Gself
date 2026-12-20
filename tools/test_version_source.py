"""号源回归：去号哈希必须与号无关、与内容有关；含号包不当号源；定号按去号哈希比对。"""
import io
import struct
import sys
import unittest
import zipfile
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))

import version_source as vs

NS = "http://schemas.android.com/apk/res/android"


def _pool(strings: list[str]) -> bytes:
    """UTF-16LE 字符串池块（count 条）。"""
    body, offsets = b"", []
    for s in strings:
        offsets.append(len(body))
        body += struct.pack("<H", len(s)) + s.encode("utf-16-le") + b"\x00\x00"
    head = struct.pack("<HHI", 0x0001, 28, 28 + 4 * len(strings) + len(body))
    meta = struct.pack("<IIIII", len(strings), 0, 0, 28 + 4 * len(strings), 0)
    return head + meta + struct.pack(f"<{len(strings)}I", *offsets) + body


def _attr(ns: int, name: int, vtype: int, data: int, raw: int = 0xFFFFFFFF) -> bytes:
    return struct.pack("<IIIHBBI", ns, name, raw, 8, 0, vtype, data)


def _element(name: int, attrs: list[bytes]) -> bytes:
    ext = struct.pack("<IIHHHHHH", 0xFFFFFFFF, name, 20, 20, len(attrs), 0, 0, 0)
    return struct.pack("<HHII", 0x0102, 16, 16 + 20 + 20 * len(attrs), 1) + b"\xff\xff\xff\xff" \
        + ext + b"".join(attrs)


def axml(version_name: str | None = "26.12.14.1.479", version_code: int | None = 479,
         package: str = "sumicya.gself") -> bytes:
    """最小二进制 AndroidManifest：<manifest package=… versionName=… versionCode=…/>。"""
    strings = ["versionName", "versionCode", "manifest", "package", "android", NS, package]
    idx = {s: i for i, s in enumerate(strings)}
    attrs = [_attr(0xFFFFFFFF, idx["package"], 0x03, idx[package])]
    if version_code is not None:
        attrs.append(_attr(idx[NS], idx["versionCode"], 0x10, version_code))
    if version_name is not None:
        strings.append(version_name)
        attrs.append(_attr(idx[NS], idx["versionName"], 0x03, len(strings) - 1))
    chunks = _pool(strings) + _element(idx["manifest"], attrs) \
        + struct.pack("<HHII", 0x0103, 16, 24, 1) + b"\xff\xff\xff\xff" + struct.pack("<II", 0xFFFFFFFF, idx["manifest"])
    return struct.pack("<HHI", 0x0003, 8, 8 + len(chunks)) + chunks


def apk(manifest: bytes, extra: dict[str, bytes] | None = None) -> bytes:
    entries = {"AndroidManifest.xml": manifest, "classes.dex": b"dex\n035\x00payload"}
    entries.update(extra or {})
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w") as z:
        for name, data in entries.items():
            z.writestr(name, data)
    return buf.getvalue()


class VersionSourceTest(unittest.TestCase):
    def test_digest_is_independent_of_the_number(self):
        base = vs.de_numbered_digest(apk(axml("26.12.14.1.479", 479)))[1]
        longer = vs.de_numbered_digest(apk(axml("26.12.14.10.1480", 1480)))[1]
        self.assertIsNotNone(base)
        self.assertEqual(base, longer)

    def test_digest_moves_when_content_moves(self):
        base = vs.de_numbered_digest(apk(axml()))[1]
        other_pkg = vs.de_numbered_digest(apk(axml(package="other.pkg")))[1]
        other_dex = vs.de_numbered_digest(apk(axml(), {"classes.dex": b"dex\n035\x00changed"}))[1]
        self.assertNotEqual(base, other_pkg)
        self.assertNotEqual(base, other_dex)

    def test_version_left_outside_manifest_is_dirty(self):
        # dex 里还带着本轮编号（旧写法 BuildConfig 内联的结果）→ 含号整包不当号源
        v = "26.12.14.1.479".encode()
        _, digest, dirty = vs.de_numbered_digest(apk(axml(), {"classes.dex": b"init " + v}))
        self.assertIsNone(digest)
        self.assertEqual(["classes.dex"], dirty)

    def test_signature_files_are_not_content(self):
        base = vs.de_numbered_digest(apk(axml()))[1]
        signed = vs.de_numbered_digest(apk(axml(), {
            "META-INF/MANIFEST.MF": b"Manifest-Version: 1.0\r\n",
            "META-INF/CERT.SF": b"Signature-Version: 1.0\r\n",
            "META-INF/CERT.RSA": b"\x30\x82",
        }))[1]
        self.assertEqual(base, signed)

    def test_module_files_are_content(self):
        base = vs.de_numbered_digest(apk(axml()))[1]
        altered = vs.de_numbered_digest(apk(axml(), {"META-INF/xposed/module.prop": b"minApiVersion=101\n"}))[1]
        self.assertNotEqual(base, altered)

    def test_manifest_without_version_is_refused(self):
        with self.assertRaises(SystemExit):
            vs.de_numbered_digest(apk(axml(version_name=None)))

    def test_next_version_uses_workflow_run_number_and_daily_content_sequence(self):
        self.assertEqual("26.12.14.1.186", vs.next_version(None, "26.12.14", 186))
        self.assertEqual("26.12.14.2.190", vs.next_version("26.12.14.1.189", "26.12.14", 190))
        self.assertEqual("26.12.15.1.191", vs.next_version("26.12.14.3.190", "26.12.15", 191))
        with self.assertRaises(ValueError):
            vs.next_version(None, "26.12.14", 0)

    def test_latest_picks_highest_version_name(self):
        rows = [("Gself-26.12.13.4.478", 5), ("Gself-26.12.14.1.479", 7),
                ("Gself-26.12.14.10.1480", 9), ("other-artifact", 11), ("Gself-26.12.14.2.3", 12)]
        self.assertEqual("26.12.14.10.1480", vs.latest(rows)[1])

    def test_settle_reuses_daily_number_with_current_run_number_and_detects_change(self):
        same = apk(axml("26.12.14.1.479", 479))
        newer = apk(axml("26.12.14.2.480", 480))          # 同内容、不同号 → 去号哈希相同
        changed = apk(axml("26.12.14.2.480", 480), {"classes.dex": b"dex\n035\x00changed"})
        with mock.patch.object(vs, "artifacts", return_value=[("Gself-26.12.14.1.479", 42)]), \
                mock.patch.object(vs, "previous_apk", return_value=same):
            upload, version, _ = vs.settle_decision("r/r", "26.12.14.2.480", newer, 480)
            self.assertEqual((False, "26.12.14.1.480"), (upload, version))
            upload, version, _ = vs.settle_decision("r/r", "26.12.14.2.480", changed, 480)
            self.assertEqual((True, "26.12.14.2.480"), (upload, version))

    def test_settle_rejects_candidate_with_wrong_workflow_run_number(self):
        with self.assertRaises(SystemExit):
            vs.settle_decision("r/r", "26.12.14.1.479", apk(axml()), 480)

    def test_settle_treats_numbered_old_artifact_as_different(self):
        old = apk(axml(), {"classes.dex": b"init 26.12.13.4.478"})   # 旧口径：dex 里带号
        new = apk(axml("26.12.14.1.480", 480))
        with mock.patch.object(vs, "artifacts", return_value=[("Gself-26.12.13.4.478", 42)]), \
                mock.patch.object(vs, "previous_apk", return_value=old):
            upload, version, _ = vs.settle_decision("r/r", "26.12.14.1.480", new, 480)
            self.assertEqual((True, "26.12.14.1.480"), (upload, version))


def main() -> int:
    names = (
        "test_digest_is_independent_of_the_number",
        "test_digest_moves_when_content_moves",
        "test_version_left_outside_manifest_is_dirty",
        "test_signature_files_are_not_content",
        "test_module_files_are_content",
        "test_manifest_without_version_is_refused",
        "test_next_version_uses_workflow_run_number_and_daily_content_sequence",
        "test_latest_picks_highest_version_name",
        "test_settle_reuses_daily_number_with_current_run_number_and_detects_change",
        "test_settle_rejects_candidate_with_wrong_workflow_run_number",
        "test_settle_treats_numbered_old_artifact_as_different",
    )
    suite = unittest.TestSuite(VersionSourceTest(name) for name in names)
    result = unittest.TextTestRunner(verbosity=2).run(suite)
    return 0 if result.wasSuccessful() else 1


if __name__ == "__main__":
    raise SystemExit(main())
