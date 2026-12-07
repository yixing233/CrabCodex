"""Build APK-bundled, per-ABI runtimes from pinned upstream artifacts.

Run from any directory: python scripts/prepare-runtime.py [--arch x86_64|aarch64]
Requires Python 3.12+, Docker Desktop (Linux containers), and network for this BUILD step.
The installed Android app needs no downloads to initialize its environment.
"""
import argparse
import concurrent.futures
import hashlib
import io
import json
from pathlib import Path
import shutil
import subprocess
import tarfile
import urllib.request
import urllib.error

ROOT = Path(__file__).resolve().parents[1]
CACHE = ROOT / '.local' / 'bundles'
ASSETS = ROOT / 'app' / 'src' / 'main' / 'assets' / 'embedded'
NATIVE = ROOT / 'app' / 'src' / 'main' / 'jniLibs'
LICENSES = ROOT / 'runtime' / 'licenses'
LOCK = ROOT / 'runtime' / 'versions.lock.json'
CODEX_VERSION = '0.173.0'
NODE_IMAGE = 'node:24-alpine@sha256:da569d43a16b0fb87cfd57abdbf55e8bf7175a19683ebca4328bbddb68061a4c'

def open_url(url):
    return urllib.request.urlopen(urllib.request.Request(url, headers={'User-Agent': 'Mozilla/5.0 codex-android-runtime-builder'}), timeout=120)

def sha(path):
    return hashlib.file_digest(path.open('rb'), 'sha256').hexdigest()

def fetch(url, path, expected=None):
    path.parent.mkdir(parents=True, exist_ok=True)
    if not path.exists() or (expected and sha(path) != expected):
        print('Fetching', path.name, flush=True)
        try:
            response = open_url(url)
        except urllib.error.HTTPError as e:
            if e.code == 403 and url.startswith('https://releases.openai.com/codex/releases/'):
                # OpenAI publishes the same SHA256-verified release in its official GitHub repo.
                response = open_url(f'https://github.com/openai/codex/releases/download/rust-v{CODEX_VERSION}/' + url.rsplit('/', 1)[-1])
            else: raise
        with response, path.with_suffix(path.suffix + '.part').open('wb') as out:
            shutil.copyfileobj(response, out)
        path.with_suffix(path.suffix + '.part').replace(path)
    if expected and sha(path) != expected:
        raise RuntimeError('SHA256 mismatch: ' + str(path))
    return path

def metadata():
    if LOCK.exists():
        return json.loads(LOCK.read_text())
    cached_metadata = ROOT / '.local/native/codex-release.json'
    if cached_metadata.exists():
        codex = json.loads(cached_metadata.read_text(encoding='utf-8-sig'))
    else:
        with open_url(f'https://releases.openai.com/codex/releases/{CODEX_VERSION}/release.json') as r:
            codex = json.load(r)
    lock = {'version': 1, 'codex': CODEX_VERSION, 'nodeImage': NODE_IMAGE, 'architectures': {}}
    for arch in ['aarch64', 'x86_64']:
        with open_url(f'https://packages.termux.dev/apt/termux-main/dists/stable/main/binary-{arch}/Packages') as r:
            index = r.read().decode()
        packages = {}
        for stanza in index.split('\n\n'):
            fields = dict(line.split(': ', 1) for line in stanza.splitlines() if ': ' in line and not line.startswith(' '))
            if fields.get('Package') in ['proot', 'libtalloc', 'libandroid-shmem']:
                packages[fields['Package']] = {
                    'version': fields['Version'], 'url': 'https://packages.termux.dev/apt/termux-main/' + fields['Filename'],
                    'sha256': fields['SHA256'],
                }
        asset = next(a for a in codex['assets'] if a['name'] == f'codex-package-{arch}-unknown-linux-musl.tar.gz')
        lock['architectures'][arch] = {'native': packages, 'codex': {'url': asset['browser_download_url'], 'sha256': asset['digest'].removeprefix('sha256:')}}
    LOCK.write_text(json.dumps(lock, indent=2) + '\n')
    return lock

def deb_data(path):
    # Debian archives are ar containers; read only the data tar member.
    with path.open('rb') as f:
        assert f.read(8) == b'!<arch>\n'
        while header := f.read(60):
            name = header[:16].decode().strip().rstrip('/')
            length = int(header[48:58])
            data = f.read(length)
            if length % 2: f.read(1)
            if name.startswith('data.tar'):
                return tarfile.open(fileobj=io.BytesIO(data), mode='r:*')
    raise RuntimeError('Missing data tar: ' + str(path))

def prepare(arch, lock):
    abi = {'aarch64': 'arm64-v8a', 'x86_64': 'x86_64'}[arch]
    platform = {'aarch64': 'linux/arm64', 'x86_64': 'linux/amd64'}[arch]
    dest = NATIVE / abi
    dest.mkdir(parents=True, exist_ok=True)
    cache = CACHE / arch
    cache.mkdir(parents=True, exist_ok=True)
    info = lock['architectures'][arch]
    LICENSES.mkdir(parents=True, exist_ok=True)
    for name, spec in info['native'].items():
        deb = fetch(spec['url'], cache / f'{name}.deb', spec['sha256'])
        with deb_data(deb) as archive:
            for member in archive:
                if not member.isfile(): continue
                if member.name.endswith('/copyright'):
                    (LICENSES / f'{name}-{arch}.txt').write_bytes(archive.extractfile(member).read())
                filename = None
                if member.name.endswith('/bin/proot'): filename = 'libproot.so'
                elif member.name.endswith('/libexec/proot/loader'): filename = 'libproot-loader.so'
                elif '/lib/libtalloc.so' in member.name: filename = 'libtalloc.so'
                elif member.name.endswith('/lib/libandroid-shmem.so'): filename = 'libandroid-shmem.so'
                if filename:
                    content = archive.extractfile(member).read()
                    # APK JNI files must end in .so. Preserve ELF offsets while shortening
                    # libtalloc's SONAME and PRoot's matching DT_NEEDED string.
                    content = content.replace(b'libtalloc.so.2\x00', b'libtalloc.so\x00\x00\x00')
                    (dest / filename).write_bytes(content)
    for name in ['libproot.so', 'libproot-loader.so', 'libtalloc.so', 'libandroid-shmem.so']:
        if not (dest / name).exists(): raise RuntimeError('Missing native library ' + str(dest / name))
    codex = fetch(info['codex']['url'], cache / 'codex.tar.gz', info['codex']['sha256'])
    dockerfile = cache / 'Dockerfile'
    dockerfile.write_text(f'''FROM {lock['nodeImage']}
RUN apk add --no-cache bash git ripgrep python3 openssh-client patch curl ca-certificates coreutils findutils diffutils tar gzip procps
COPY codex.tar.gz /tmp/codex.tar.gz
RUN mkdir -p /opt/codex && tar -xzf /tmp/codex.tar.gz -C /opt/codex && rm /tmp/codex.tar.gz
RUN find /opt/codex -maxdepth 3 -type f | head -25
RUN test -x /opt/codex/bin/codex && ln -s /opt/codex/bin/codex /usr/local/bin/codex
RUN mkdir -p /root/projects /tmp /opt/codex-android && chmod 1777 /tmp && codex --version && node --version && git --version
''')
    tag = 'codex-android-runtime:' + arch
    subprocess.run(['docker', 'build', '--platform', platform, '-t', tag, str(cache)], check=True)
    container = subprocess.check_output(['docker', 'create', '--platform', platform, tag], text=True).strip()
    export = cache / 'rootfs.tar'
    try:
        subprocess.run(['docker', 'export', '-o', str(export), container], check=True)
    finally:
        subprocess.run(['docker', 'rm', container], check=True)
    ASSETS.mkdir(parents=True, exist_ok=True)
    target = ASSETS / f'rootfs-{abi}.bundle'
    with tarfile.open(export) as source, tarfile.open(target, 'w:gz', compresslevel=6, format=tarfile.PAX_FORMAT) as out:
        for entry in source:
            name = entry.name.lstrip('./')
            if name in ['.dockerenv', 'etc/hostname', 'etc/hosts', 'etc/resolv.conf'] or name.split('/')[0] in ['dev', 'proc', 'sys']:
                continue
            if not (entry.isfile() or entry.isdir() or entry.issym() or entry.islnk()): continue
            entry.uid = entry.gid = 0
            out.addfile(entry, source.extractfile(entry) if entry.isfile() else None)
    print(f'Prepared {abi}: {target.stat().st_size // 1024 // 1024} MiB', flush=True)
    return abi, {'asset': target.name, 'sha256': sha(target), 'bytes': target.stat().st_size,
                 'unpackedBytes': export.stat().st_size, 'codex': CODEX_VERSION,
                 'native': {p.name: sha(p) for p in dest.glob('*.so')}}

if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--arch', choices=['aarch64', 'x86_64'], action='append')
    parser.add_argument('--registry-mirror', help='Optional registry mirror; the pinned OCI digest is preserved')
    args = parser.parse_args()
    lock = metadata()
    if args.registry_mirror:
        lock['nodeImage'] = lock['nodeImage'].replace('node:', args.registry_mirror.rstrip('/') + '/library/node:')
    manifest_file = ASSETS / 'manifest.json'
    manifest = json.loads(manifest_file.read_text()) if manifest_file.exists() else {'version': 1, 'architectures': {}}
    # Parallel image construction is independent per ABI; file outputs do not overlap.
    failures = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
        futures = [pool.submit(prepare, arch, lock) for arch in args.arch or ['aarch64']]
        for future in concurrent.futures.as_completed(futures):
            try:
                abi, entry = future.result()
                manifest['architectures'][abi] = entry
                manifest_file.write_text(json.dumps(manifest, indent=2) + '\n')
            except Exception as e:
                failures.append(e)
                print('Runtime build failed:', e, flush=True)
    if failures: raise SystemExit(1)
