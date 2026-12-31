"""本地、Actions 和 APK 规则的反例；不接触 GitHub 或设备。"""
import ast
import io
import json
import os
import subprocess
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest.mock import patch

if __package__:
    from . import apkcheck, check, deadcode
    from .test_version_source import axml
else:
    import apkcheck
    import check
    import deadcode
    from test_version_source import axml


class RepositoryChecksTest(unittest.TestCase):
    def test_repository_identity_ignores_checkout_directory(self):
        with tempfile.TemporaryDirectory() as folder, patch.object(check, 'ROOT', Path(folder)), \
                patch.dict(os.environ, {}, clear=False):
            os.environ.pop('GITHUB_REPOSITORY', None)
            self.assertEqual('', check.repo_slug())
            subprocess.run(['git', 'init', '-q', folder], check=True)
            subprocess.run(['git', '-C', folder, 'remote', 'add', 'origin', 'git@github.com:Sumicya/Gself.git'], check=True)
            self.assertEqual('Sumicya/Gself', check.repo_slug())
            os.environ['GITHUB_REPOSITORY'] = 'owner/Fork'
            self.assertEqual('owner/Fork', check.repo_slug())

    def test_unauthenticated_query_requires_a_valid_empty_list(self):
        with patch.dict(os.environ, {}, clear=True), patch.object(check.shutil, 'which', return_value=None), \
                patch.object(check, 'urlopen', side_effect=[io.BytesIO(b'[]'), io.BytesIO(b'{}')]), \
                patch.object(check, 'fail') as fail:
            check.releases('owner/repo')
            fail.assert_called_once()
            self.assertIn('tags', fail.call_args.args[1])

    def test_ci_failure_does_not_retry_anonymously(self):
        with patch.dict(os.environ, {'GITHUB_ACTIONS': 'true'}), patch.object(check, 'urlopen') as public, \
                patch.object(check.subprocess, 'run', side_effect=subprocess.CalledProcessError(1, 'gh')), \
                patch.object(check, 'fail') as fail:
            check.releases('owner/repo')
            self.assertEqual(2, fail.call_count)
            public.assert_not_called()

    def test_kotlin_import_cannot_count_itself_or_a_comment(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            (root / 'Subject.kt').write_text('import demo.ClassName as Alias\n// Alias\nimport demo.Used\nUsed()\n')
            with patch.object(deadcode, 'KOTLIN_MAIN', root), patch.object(deadcode, 'KOTLIN_TEST', root / 'empty'):
                self.assertEqual(['Subject.kt:1 import 无人使用  Alias'], deadcode.kotlin_problems()[0])
        declaration = 'internal inline fun <T> MutableList<T>.rollbackOnFailure()'
        self.assertEqual('rollbackOnFailure', deadcode.DECL.match(declaration).group(2))

    def test_python_import_must_be_read_in_the_importing_file(self):
        tree = ast.parse('from os import (getcwd as cwd,\n    getpid)\nprint(cwd(), "getpid")')
        self.assertEqual(['sample.py:2 import 无人使用  getpid'], deadcode.unused_python_imports(tree, Path('sample.py')))

    def test_blindspots_require_local_paths_and_nonblank_fields(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder) / 'project'
            root.mkdir()
            scope = root / 'blindspots.json'
            (root / 'outside').symlink_to(root.parent)
            row = {'path': scope.name, 'why': 'reason', 'limit': 'limit'}
            with patch.object(deadcode, 'ROOT', root), patch.object(deadcode, 'SCOPE', scope):
                for change in ({}, {'path': '.'}, {'path': 'outside'}, {'path': str(scope)}, {'limit': ' '}):
                    data = {kind: [row] for kind in deadcode.SCOPES}
                    data['excluded'] = [row | change]
                    scope.write_text(json.dumps(data))
                    self.assertEqual(bool(change), bool(deadcode.scope_problems()[0]), change)


class ApkChecksTest(unittest.TestCase):
    def test_dev_and_release_numbers_are_mutually_exclusive(self):
        with patch.dict(os.environ, {}, clear=True):
            for name, code, dev, valid in (
                ('dev-1', 1, True, True), ('dev-1', 1, False, False), ('dev-2', 1, True, False),
                ('26.12.31.1.274', 274, False, True), ('26.12.31.1.274', 274, True, False),
                ('26.12.31.1.274', 275, False, False),
            ):
                problems = []
                apkcheck.check_version_metadata(axml(name, code), problems, dev=dev)
                self.assertEqual(valid, not problems, (name, code, dev, problems))

    def test_scope_is_exact_and_ignores_comments(self):
        for scope, valid in [('system\ncom.google.android.gms', True), ('system\n# com.google.android.gms', False),
                             ('system\ncom.google.android.gms.extra', False), ('system\ncom.google.android.gms\nother', False)]:
            with zipfile.ZipFile(io.BytesIO(), 'w') as apk:
                for path in (check.ROOT / 'app/src/main/resources/META-INF/xposed').iterdir():
                    apk.writestr('META-INF/xposed/' + path.name, scope if path.name == 'scope.list' else path.read_bytes())
                problems = []
                apkcheck.check_xposed(apk, problems)
                self.assertEqual(valid, not problems, (scope, problems))


if __name__ == '__main__':
    unittest.main()
