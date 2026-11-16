#!/usr/bin/env python3
"""Fetch only the pinned upstream libFLAC source used by the JNI module."""
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DEST = ROOT / 'decoder-flac/src/main/jni/libflac'
COMMIT = '1507800de4b70e21be71f38caa0d9079d0bc6e45'  # xiph/flac 1.5.0

def main():
    if not DEST.exists():
        DEST.mkdir(parents=True)
        subprocess.run(['git', 'init', str(DEST)], check=True, capture_output=True)
        subprocess.run(['git', '-C', str(DEST), 'remote', 'add', 'origin', 'https://github.com/xiph/flac.git'], check=True)
    head = subprocess.run(['git', '-C', str(DEST), 'rev-parse', 'HEAD'], capture_output=True, text=True)
    if head.returncode or head.stdout.strip() != COMMIT:
        subprocess.run(['git', '-C', str(DEST), 'fetch', '--depth=1', 'origin', COMMIT], check=True)
        subprocess.run(['git', '-C', str(DEST), 'checkout', '--detach', COMMIT], check=True)
    actual = subprocess.check_output(['git', '-C', str(DEST), 'rev-parse', 'HEAD'], text=True).strip()
    if actual != COMMIT:
        raise RuntimeError('libFLAC revision mismatch')
    print('libFLAC verified at', actual)

if __name__ == '__main__':
    main()
