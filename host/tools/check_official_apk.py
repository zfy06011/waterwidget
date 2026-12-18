"""Validate publisher signatures, payload separation and post-R8 plugin linkage."""
import base64
from hashlib import sha256
from io import BytesIO
import json
from pathlib import Path
import re
import struct
import sys
from zipfile import ZipFile

from cryptography.hazmat.primitives.serialization import load_der_public_key
from official_plugins import IDS, PIN

PLATFORM = ('Ljava/', 'Ljavax/', 'Landroid/', 'Lorg/json/', 'Ldalvik/', 'Lorg/w3c/', 'Lorg/xml/')

# Only platform members inherited by the plugin ABI. Resolve them through actual
# parent descriptors, never by accepting a matching name on an arbitrary class.
INHERITED = {
    'Ljava/lang/Object;': {
        ('toString', '()Ljava/lang/String;'), ('hashCode', '()I'),
        ('equals', '(Ljava/lang/Object;)Z'), ('getClass', '()Ljava/lang/Class;'),
    },
    'Ljava/lang/Enum;': {('ordinal', '()I'), ('name', '()Ljava/lang/String;')},
    'Ljava/lang/Throwable;': {('getMessage', '()Ljava/lang/String;')},
    'Landroid/app/Activity;': {
        ('isDestroyed', '()Z'), ('isFinishing', '()Z'),
        ('startActivity', '(Landroid/content/Intent;)V'),
        ('startActivity', '(Landroid/content/Intent;Landroid/os/Bundle;)V'),
        ('getApplicationContext', '()Landroid/content/Context;'),
    },
}
PLATFORM_PARENT = {
    'Ljava/io/IOException;': 'Ljava/lang/Exception;',
    'Ljava/lang/IllegalStateException;': 'Ljava/lang/RuntimeException;',
    'Ljava/lang/RuntimeException;': 'Ljava/lang/Exception;',
    'Ljava/lang/Exception;': 'Ljava/lang/Throwable;',
    'Ljava/lang/Throwable;': 'Ljava/lang/Object;',
    'Ljava/lang/Enum;': 'Ljava/lang/Object;',
}


def parse_dex(data, keep_members=False):
    def u32(offset):
        return struct.unpack_from('<I', data, offset)[0]

    def varint(p):
        value = 0
        shift = 0
        while True:
            b = data[p]
            p += 1
            value |= (b & 127) << shift
            if b < 128:
                return value, p
            shift += 7

    def table(offset, fmt):
        count, pos = struct.unpack_from('<II', data, offset)
        fmt = '<' + fmt
        return struct.iter_unpack(fmt, data[pos:pos+count*struct.calcsize(fmt)])

    def typelist(pos):
        if not pos:
            return ()
        return tuple(types[t] for t, in struct.iter_unpack('<H', data[pos+4:pos+4+2*u32(pos)]))

    def string(p):
        _, p = varint(p)
        return data[p:data.index(b'\0', p)].decode('utf8', 'replace')

    strings = [string(i) for i, in table(56, 'I')]
    types = [strings[i] for i, in table(64, 'I')]
    proto = ['(' + ''.join(typelist(p)) + ')' + types[r] for r, p in table(72, '4xII')]
    fields = [(types[c], strings[n], types[t]) for c, t, n in table(80, 'HHI')]
    methods = [(types[c], strings[n], proto[t]) for c, t, n in table(88, 'HHI')]
    classes = {}
    for ci, flags, parent, interfaces, pos in table(96, 'IIII8xI4x'):
        bases = list(typelist(interfaces))
        if parent != 0xffffffff:
            bases.append(types[parent])
        members = {}
        classes[types[ci]] = (flags, bases, members)
        if not pos:
            continue
        counts = []
        for _ in range(4):
            n, pos = varint(pos)
            counts.append(n)
        for section, count in enumerate(counts):
            index = 0
            for _ in range(count):
                diff, pos = varint(pos)
                index += diff
                visibility, pos = varint(pos)
                if section >= 2:
                    _, pos = varint(pos)
                member = (fields if section < 2 else methods)[index]
                members[member[1:]] = visibility
    refs = {t.lstrip('[') for t in types if t.lstrip('[').startswith('L')}
    return classes, refs, (fields+methods if keep_members else [])


def check(apk):
    with ZipFile(apk) as z:
        host = {}
        for file in z.namelist():
            if re.fullmatch(r'classes\d*\.dex', file):
                classes, _, _ = parse_dex(z.read(file))
                host.update(classes)
        assert host
        files = {f for f in z.namelist() if f.endswith('.wplug')}
        assert files == {'assets/builtin-wplug/' + i + '.wplug' for i in IDS}, files
        assert not any(c.startswith(('Lcom/water/widget/plugin/xiqueer/', 'Lcom/water/widget/plugin/daomeng/',
                                     'Lcom/water/widget/plugin/weilai/api/', 'Lcom/water/widget/plugin/weilai/repository/',
                                     'Lcom/water/widget/official/')) for c in host)
        used = set()
        declared = set()
        checked = set()
        errors = set()

        def find(owner, name, signature):
            pending = [owner]
            seen = set()
            while pending:
                t = pending.pop()
                if t in seen:
                    continue
                seen.add(t)
                if t not in host:
                    if (name, signature) in INHERITED.get(t, ()):
                        return True
                    if t in PLATFORM_PARENT:
                        pending.append(PLATFORM_PARENT[t])
                    continue
                _, bases, members = host[t]
                if (name, signature) in members:
                    return bool(members[name, signature] & 5)
                pending.extend(bases)
            return False

        for path in sorted(files):
            id = Path(path).stem
            archive = z.read(path)
            with ZipFile(BytesIO(archive)) as plugin:
                assert sorted(plugin.namelist()) == ['backend.dex', 'plugin.json', 'signature.ed25519']
                raw = plugin.read('plugin.json')
                manifest = json.loads(raw)
                key = base64.b64decode(manifest['signerPublicKey'])
                assert sha256(key).hexdigest() == PIN
                load_der_public_key(key).verify(plugin.read('signature.ed25519'), raw)
                assert manifest['id'] == 'builtin.'+id and manifest['hostApi'] == 1
                assert manifest['schemaVersion'] == 3
                assert manifest['capabilities'] == [{'id': 'official.'+id, 'required': True}]
                dex = plugin.read('backend.dex')
                assert sha256(dex).hexdigest() == manifest['entrySha256']
                classes, refs, members = parse_dex(dex, True)
                entry = 'Lcom/water/widget/official/'+id+'/Entry;'
                access, parents, methods = classes[entry]
                assert access & 1 and methods['<init>', '()V'] & 1
                assert 'Lcom/water/widget/flutter/OfficialEntry;' in parents
                create = ('(Lcom/water/widget/ConfigActivity;Lcom/water/widget/flutter/ModuleSystemScreens;)'
                          'Lcom/water/widget/flutter/ModuleBackend;')
                assert methods['create', create] & 1
                assert host['Lcom/water/widget/flutter/OfficialEntry;'][2]['create', create] & 1
                assert not (classes.keys() & (host.keys() | declared)), id + ': duplicate backend'
                declared.update(classes)
                external = {c for c in refs - classes.keys() if not c.startswith(PLATFORM)}
                used.update(external)
                for c in external:
                    if c not in host or not host[c][0] & 1:
                        errors.add('Missing or inaccessible class ' + c)
                for owner, name, signature in members:
                    if owner in external:
                        checked.add((owner, name, signature))
                        if not find(owner, name, signature):
                            errors.add('Missing or inaccessible member ' + owner + name + signature)
                print(id, manifest['version'], len(classes), 'classes,', len(manifest['pages']), 'routes')
        print(len(declared), 'plugin classes,', len(used), 'host types,', len(checked), 'host member references')
        if errors:
            raise ValueError('\n'.join(sorted(errors)))
        print('Signatures, package separation and member resolution passed')


if __name__ == '__main__':
    check(Path(sys.argv[1]))
