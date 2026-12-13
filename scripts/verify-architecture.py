#!/usr/bin/env python3
"""Check daemon package direction, Binder mirrors and the compiled plugin SDK."""
import argparse
import difflib
import os
from pathlib import Path
import re
import subprocess

ROOT = Path(__file__).resolve().parents[1]
DAEMON = Path('io/github/lengsukq/opaldesk/daemon')
PACKAGE = '.'.join(DAEMON.parts)
BASE = ROOT / 'scripts/baselines'


def graph(root):
    edges = set()
    refs = re.compile(r'\b' + re.escape(PACKAGE) + r'\s*\.\s*(\w+)([\w.]*)')
    for folder in ['bridge/src', 'shared/plugins/src']:
        source = root / folder / DAEMON
        for file in source.rglob('*.java'):
            code = re.sub(r'//[^\n]*|/\*.*?\*/|"(?:\\.|[^"\\])*"', '', file.read_text(), flags=re.S)
            path = file.relative_to(source)
            src = path.parts[0] if len(path.parts) > 1 else 'root'
            for name, tail in refs.findall(code):
                dst = name if name[0].islower() else 'root'
                if src != dst:
                    edges.add((src, dst))
                if path.parts[:3] == ('plugin', 'sdk', 'projection') and (
                        dst != 'plugin' or not tail.startswith('.sdk.')):
                    raise ValueError(f'{path} imports a host implementation: {name}{tail}')
    if not edges:
        raise ValueError('Empty daemon graph')
    return edges


def cycles(edges):
    reach = set(edges)
    while True:
        more = {(a, d) for a, b in reach for c, d in edges if b == c} - reach
        if not more:
            break
        reach.update(more)
    return sorted({tuple(sorted(b for x, b in reach if x == a and (b, a) in reach))
                   for a, b in reach if a == b})


def render(edges):
    return ''.join(f'{a} -> {b}\n' for a, b in sorted(edges))


def verify_binder():
    daemon = ROOT / 'bridge/src' / DAEMON
    java = (daemon / 'ipc/BridgeProtocol.java').read_text()
    model = (daemon / 'compositor/WindowContract.java').read_text()
    kotlin = (ROOT / 'helper/src/io/github/lengsukq/opaldesk/protocol/BridgeProtocol.kt').read_text()
    literals = dict(re.findall(r'public static final \w+ (\w+) = ([^;]+);', model))
    host = dict(re.findall(r'public static final \w+ (\w+) = ([^;]+);', java))
    host['PROVIDER_AUTHORITY'] = host['HELPER_PROVIDER_AUTHORITY']
    for field in ['TRACKPAD_TOUCH_SWIPE', 'ACTION_NEED_BINDER', 'PROTOCOL_VERSION', 'BINDER_DESC', 'CTL_SOCKET_NAME', 'PROVIDER_AUTHORITY']:
        if host[field] != re.search(r'const val ' + field + r' = ([^\n]+)', kotlin)[1].strip():
            raise ValueError(f'Binder mismatch: {field}')
    for obj, prefix in [('Tx', 'TX_'), ('WinState', 'STATE_'), ('WinAction', 'WIN_ACTION_'), ('Presentation', 'PRES_')]:
        body = kotlin.split('object ' + obj + ' {')[1].split('\n    }')[0]
        client = {prefix + k: v for k, v in re.findall(r'const val (\w+) = (\S+)', body)}
        expected = {k: literals[v.split('.')[1]] if v.startswith('WindowContract.') else v
                    for k, v in host.items() if k.startswith(prefix)}
        if not expected or client != expected:
            raise ValueError(f'{obj} mismatch: {sorted(client.items() ^ expected.items())}')
        if obj == 'Tx':
            codes = [int(n, 0) for n in client.values()]
            if len(codes) != len(set(codes)) or 60 in codes:
                raise ValueError('Duplicate transaction or retired transaction 60')
            print(f'Binder v{host["PROTOCOL_VERSION"]}: {len(codes)} transactions')


def abi(classes):
    sdk = classes / DAEMON / 'plugin/sdk'
    names = sorted('.'.join(p.relative_to(classes).with_suffix('').parts)
                   for p in sdk.rglob('*.class') if not re.search(r'\$\d+', p.stem))
    if not names:
        raise ValueError('Compile :bridge:classes first')
    javap = str(Path(os.environ['JAVA_HOME']) / 'bin/javap') if 'JAVA_HOME' in os.environ else 'javap'
    raw = subprocess.check_output([javap, '-classpath', str(classes), '-public', '-s', '-constants', *names], text=True)
    return ''.join(line + '\n' for line in raw.splitlines() if line and not line.startswith('Compiled from'))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--classes', type=Path)
    parser.add_argument('--print-abi', action='store_true')
    parser.add_argument('--print-graph', type=Path)
    args = parser.parse_args()
    if args.print_graph:
        print(render(graph(args.print_graph)), end='')
        return
    if args.print_abi:
        print(abi(args.classes), end='')
        return
    verify_binder()
    edges = graph(ROOT)
    allowed = (BASE / 'daemon-edges.txt').read_text()
    if render(edges) != allowed:
        raise ValueError('Review dependency changes. Remove obsolete edges from the baseline.\n' +
                         ''.join(difflib.unified_diff(allowed.splitlines(True), render(edges).splitlines(True))))
    print(f'{len(edges)} edges, historical components: {cycles(edges)}')
    if args.classes:
        actual = abi(args.classes)
        expected = (BASE / 'plugin-sdk.txt').read_text()
        if expected != actual:
            raise ValueError('Plugin SDK ABI changed\n' +
                             ''.join(difflib.unified_diff(expected.splitlines(True), actual.splitlines(True))))
        print('Plugin SDK ABI OK')


if __name__ == '__main__':
    main()
