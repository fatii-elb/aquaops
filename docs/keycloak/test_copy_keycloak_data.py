import importlib.util
import io
import os
from pathlib import Path
import tarfile
import tempfile
import unittest

spec = importlib.util.spec_from_file_location('copy_keycloak_data', Path(__file__).with_name('copy-keycloak-data.py'))
m = importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)


def archive(name='./keycloakdb.mv.db', data=b'fixture-h2-database', symlink=False):
    out = io.BytesIO()
    with tarfile.open(fileobj=out, mode='w') as tar:
        item = tarfile.TarInfo(name)
        if symlink:
            item.type = tarfile.SYMTYPE
            item.linkname = '/etc/passwd'
        else:
            item.size = len(data)
        tar.addfile(item, None if symlink else io.BytesIO(data))
    out.seek(0)
    return out


class CopyTests(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name) / 'data'
        self.backup = Path(tmp.name) / 'backup'
        self.root.mkdir()
        self.backup.mkdir()

    def copy(self, tar):
        m.copy_h2(tar, self.root, self.backup, os.getuid(), os.getgid())

    def test_copy_and_backup(self):
        self.copy(archive())
        self.assertEqual((self.root / 'h2/keycloakdb.mv.db').read_bytes(), b'fixture-h2-database')
        self.assertEqual((self.backup / 'h2/keycloakdb.mv.db').read_bytes(), b'fixture-h2-database')
        self.assertEqual(self.backup.stat().st_mode & 0o777, 0o700)
        self.assertFalse(any(x.name.startswith('.migration-') for x in self.root.iterdir()))

    def test_no_overwrite_target(self):
        (self.root / 'existing').write_text('retain')
        with self.assertRaises(ValueError): self.copy(archive())
        self.assertEqual((self.root / 'existing').read_text(), 'retain')

    def test_no_overwrite_backup(self):
        (self.backup / 'existing').write_text('retain')
        with self.assertRaises(ValueError): self.copy(archive())
        self.assertFalse(any(self.root.iterdir()))

    def test_invalid_archive(self):
        for name, data, link in [('not-a-database', b'x', False), ('keycloakdb.mv.db', b'', False), ('../keycloakdb.mv.db', b'x', False), ('keycloakdb.mv.db', b'', True)]:
            with self.subTest(name=name, link=link):
                with self.assertRaises(ValueError): self.copy(archive(name, data, link))
                self.assertFalse(any(self.root.iterdir()))
                self.assertFalse(any(self.backup.iterdir()))

if __name__ == '__main__': unittest.main()
