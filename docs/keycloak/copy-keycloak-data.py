#!/usr/bin/env python3
"""Copy an offline H2 archive into an empty Docker volume and separate backup."""
import hashlib
import os
from pathlib import Path, PurePosixPath
import shutil
import sys
import tarfile
import tempfile


def digest(path):
    with path.open('rb') as source:
        return hashlib.file_digest(source, 'sha256').digest()


def copy_h2(stream, root, backup, uid=1000, gid=0):
    root, backup = Path(root), Path(backup)
    if any(root.iterdir()) or any(backup.iterdir()):
        raise ValueError('Volume de migration ou de sauvegarde non vide')
    os.chmod(backup, 0o700)
    with tempfile.TemporaryDirectory(prefix='.migration-', dir=root) as tmp:
        staged = Path(tmp) / 'h2'
        staged.mkdir(mode=0o750)
        with tarfile.open(fileobj=stream, mode='r|*') as archive:
            for member in archive:
                path = PurePosixPath(member.name)
                if not (member.isfile() or member.isdir()) or path.is_absolute() or '..' in path.parts:
                    raise ValueError('Archive H2 inattendue')
                archive.extract(member, staged, filter='data')
        dbs = list(staged.rglob('*.mv.db'))
        if len(dbs) != 1 or dbs[0].parent != staged or dbs[0].stat().st_size == 0:
            raise ValueError('Base H2 absente ou invalide')
        # Independent backup first; verify exact bytes before publishing the new volume.
        shutil.copytree(staged, backup / 'h2')
        for source in staged.rglob('*'):
            if source.is_file() and digest(source) != digest(backup / 'h2' / source.relative_to(staged)):
                raise ValueError('Sauvegarde H2 incomplète')
        for path in [staged, *staged.rglob('*')]:
            os.chown(path, uid, gid)
        os.chmod(staged, 0o750)
        os.chown(root, uid, gid)
        os.chmod(root, 0o750)
        # Publish the database directory atomically, within the same volume.
        os.replace(staged, root / 'h2')


if __name__ == '__main__':
    try:
        copy_h2(sys.stdin.buffer, '/data', '/backup')
    except (ValueError, OSError, tarfile.TarError):
        # Database and archive contents must never be printed.
        sys.exit('Migration H2 refusée : archive invalide, sauvegarde ou volume non vide.')
