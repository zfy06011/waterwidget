"""Build pinned, first-party WPlug v3 archives from a publisher-only Kotlin compilation."""
import argparse
from hashlib import sha256
import json
from pathlib import Path
import re
import subprocess
import tempfile
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED
from wplug import fingerprint, load_key

ROOT = Path(__file__).resolve().parents[1] / 'android'
CLASSES = ROOT / 'app/build/intermediates/built_in_kotlinc/release/compileReleaseKotlin/classes'
BASE = 'com/water/widget/'
IDS = ('water', 'door', 'xiqueer', 'weilai', 'daomeng')
PIN = 'eaed5d161f2dec937a4502e32bc101453f7e90637a1e80c37a0b5e01a4f06c98'


def owns(plugin, path):
    if path.startswith(f'official/{plugin}/'):
        return True
    if plugin == 'xiqueer':
        return path.startswith(('plugin/xiqueer/', 'flutter/AcademicModule', 'flutter/AcademicResultKt'))
    if plugin == 'daomeng':
        return path.startswith(('plugin/daomeng/', 'flutter/DreamModule'))
    if plugin == 'weilai':
        return (path.startswith(('flutter/CampusModule', 'flutter/CampusResultKt', 'flutter/CampusReadCache',
                                'plugin/weilai/api/', 'plugin/weilai/auth/', 'plugin/weilai/repository/',
                                'plugin/weilai/model/')) and not path.startswith('plugin/weilai/model/PayLaunch'))
    return False


def add(archive, name, data):
    archive.writestr(ZipInfo(name), data, compress_type=ZIP_DEFLATED)


def build(args):
    key = load_key(args.key)
    public, digest = fingerprint(key)
    if digest != PIN:
        raise ValueError('Unexpected publisher')
    source = (ROOT / 'flutter_ui/lib/observatory/catalog.dart').read_text(encoding='utf8')
    catalog = {i: (title, re.findall(r'StarFeature\("([a-z]+)", "([^"]+)"', block))
               for i, title, block in re.findall(r'StarPlugin\(\s*"([a-z]+)",\s*"([^"]+)",(.*?)\n  \),', source, re.S)}
    if set(catalog) != set(IDS) or sum(len(x[1]) for x in catalog.values()) != 36:
        raise ValueError('Unexpected route catalogue')
    files = sorted((CLASSES / BASE).rglob('*.class'))
    args.out.mkdir(parents=True, exist_ok=True)
    for plugin in ([args.only] if args.only else IDS):
        with tempfile.TemporaryDirectory(dir=args.out.parent) as tmp:
            jar = Path(tmp) / 'input.jar'
            with ZipFile(jar, 'w') as archive:
                for file in files:
                    if owns(plugin, file.relative_to(CLASSES / BASE).as_posix()):
                        add(archive, file.relative_to(CLASSES).as_posix(), file.read_bytes())
                if BASE + 'official/' + plugin + '/Entry.class' not in archive.namelist():
                    raise ValueError('Missing publisher classes for ' + plugin)
            subprocess.run([args.java, '-cp', args.d8,
                            'com.android.tools.r8.D8', '--release', '--min-api', '33',
                            '--lib', args.sdk / 'platforms/android-37.0/android.jar',
                            '--output', tmp, jar], check=True)
            dex = (Path(tmp) / 'classes.dex').read_bytes()
            if len(dex) > 4 * 1024 * 1024 or (Path(tmp) / 'classes2.dex').exists():
                raise ValueError('Plugin exceeds the single DEX limit')
        title, rows = catalog[plugin]
        manifest = dict(schemaVersion=3, hostApi=1, id='builtin.'+plugin, name=title,
                        version=args.version, description=title+'官方独立插件', category='campus',
                        signerPublicKey=public, entrySha256=sha256(dex).hexdigest(), domains=[],
                        capabilities=[dict(id='official.'+plugin, required=True)],
                        pages=[dict(id=plugin+'.'+page, title=label) for page, label in rows])
        raw = json.dumps(manifest, ensure_ascii=False, separators=(',', ':')).encode()
        target = args.out / (plugin+'.wplug')
        with ZipFile(target.with_suffix('.tmp'), 'w') as archive:
            add(archive, 'plugin.json', raw)
            add(archive, 'backend.dex', dex)
            add(archive, 'signature.ed25519', key.sign(raw))
        target.with_suffix('.tmp').replace(target)
        print(plugin, args.version, len(rows), len(dex), sha256(target.read_bytes()).hexdigest())


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--key', required=True, type=Path)
    parser.add_argument('--sdk', required=True, type=Path)
    parser.add_argument('--java', required=True, type=Path)
    parser.add_argument('--d8', required=True, type=Path, help="AGP 9.3 builder jar with D8 matching Kotlin 2.4")
    parser.add_argument('--only', choices=IDS)
    parser.add_argument('--version', default='3.0.0')
    parser.add_argument('--out', type=Path, default=ROOT / 'app/build/official-assets/builtin-wplug')
    build(parser.parse_args())
