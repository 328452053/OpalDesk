#!/usr/bin/env python3
"""Export stable message keys for translators and migrate simple, non-sensitive Kotlin UI text."""
import argparse
import hashlib
import json
import re
from pathlib import Path
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parent.parent
TARGETS = {"helper": "android-host", "receiver": "android-cast"}
NATIVE_OR_PROTECTED = re.compile(
    r"(?:^|/)(?:adb|auth|bootstrap|security|permissions?|notifications?|diagnostics|update|ipc|service|network|"
    r"plugins?|uiinput|interop)(?:/|$)|"
    r"(?:Activation|Pairing|Permission|Trust|Security|Feedback|Diagnostics|Update|OfficialPlugin|PluginSettings|"
    r"Privacy|Unlock|Confirm|Delete|Reset|Sentry|Adb|Shizuku|RemoteCommand|RemoteAccess|WidgetActionRouter)",
    re.IGNORECASE,
)
UNSAFE_TEXT = re.compile(
    r"\b(?:allow|permission|password|pairing|install|uninstall|remove|delete|reset|trust|certificate|"
    r"authorized|authorize|authenticat[eion]+|disconnect|disconnecting|token|warning|consent|"
    r"shizuku|root|wipe|secret|pin|confirm|clear data)\b|"
    r"授权|权限|配对|信任|密码|签名|验证码|卸载|删除|确认|清空|恢复默认|断开|风险",
    re.IGNORECASE,
)
TOKEN = r'"(?:\\.|[^\\\"$\r\n])*"'
IF_STRING = re.compile(r"\bif\s*\(\s*(isZh|zh|chinese)\s*\)\s*(" + TOKEN + r")\s*else\s*(" + TOKEN + r")")
DECLARED = re.compile(r'\bpackText\(\s*("[-a-z0-9._]+"),\s*(' + TOKEN + r'),\s*(' + TOKEN + r')')
NATIVE_CALL = re.compile(r"(?<![\w.])getString(?=\(\s*R\.string\.)")
CONTEXT_CALL = re.compile(r"\b(activity|context|ctx|applicationContext)\.getString(?=\(\s*R\.string\.)")
RESOURCES_CALL = re.compile(r"\bresources\.getString(?=\(\s*R\.string\.)")


def message_key(path: Path, english: str) -> str:
    words = re.findall(r"[a-z0-9]+", english.lower())[:5]
    name = re.sub(r"([a-z0-9])([A-Z])", r"\1_\2", path.stem).lower()
    digest = hashlib.sha256((name + "\x00" + english).encode()).hexdigest()[:8]
    return ".".join(("ui", name, "_".join(words)[:36] or "label", digest))


def replace_literal(path: Path, match: re.Match) -> str:
    condition, chinese_source, english_source = match.groups()
    try:
        chinese, english = json.loads(chinese_source), json.loads(english_source)
    except ValueError:
        return match.group()
    if not english.strip() or not chinese.strip() or UNSAFE_TEXT.search(english + " " + chinese):
        return match.group()
    return f'packText("{message_key(path, english)}", {english_source}, {chinese_source}, {condition})'


def ensure_import(code: str, name: str) -> str:
    if f"import {name}" in code:
        return code
    imports = list(re.finditer(r"^import .+\n", code, re.MULTILINE))
    if imports:
        end = imports[-1].end()
        return code[:end] + f"import {name}\n" + code[end:]
    return re.sub(r"^(package .+\n)", rf"\1\nimport {name}\n", code, count=1, flags=re.MULTILINE)


def transform(path: Path, target: str, original: str) -> str:
    relative = path.relative_to(ROOT).as_posix()
    if NATIVE_OR_PROTECTED.search(relative) or path.stem.startswith(("PackLocalized", "ExtensionCenter", "ResourcePack",
                                                                    "ReceiverLanguagePacks", "LanguagePriority")):
        return original
    code = IF_STRING.sub(lambda m: replace_literal(path, m), original)
    if code != original:
        ns = "io.github.lengsukq.opaldesk." + ("ui" if target == "android-host" else "l10n")
        code = ensure_import(code, ns + ".packText")
    if target == "android-host" and ".ui.res.stringResource\n" in code:
        code = code.replace("import androidx.compose.ui.res.stringResource\n",
                            "import io.github.lengsukq.opaldesk.ui.packStringResource as stringResource\n")
    if target == "android-cast":
        code = CONTEXT_CALL.sub(r"\1.packString", code)
        if "/ui/" in relative:
            code = NATIVE_CALL.sub("packString", code)
            code = RESOURCES_CALL.sub("resources.packResourceString", code)
        if ".packString(" in code or code.count("packString(") > original.count("packString("):
            code = ensure_import(code, "io.github.lengsukq.opaldesk.l10n.packString")
        if "resources.packResourceString(" in code:
            code = ensure_import(code, "io.github.lengsukq.opaldesk.l10n.packResourceString")
    return code


def resources(module: str, target: str) -> dict:
    messages = {}
    for path in sorted((ROOT / module / "res" / "values").glob("*.xml")):
        for entry in ElementTree.parse(path).getroot():
            if entry.tag != "string" or entry.get("translatable") == "false":
                continue
            name = entry.get("name")
            if name:
                messages[f"{target}.res.{name}"] = "".join(entry.itertext())
    return messages


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="migrate source in the current checkout")
    parser.add_argument("--export", type=Path, help="write built-in key dictionary for translator onboarding")
    args = parser.parse_args()
    dictionary = {}
    count = 0
    for module, target in TARGETS.items():
        dictionary.update(resources(module, target))
        for path in sorted((ROOT / module / "src").rglob("*.kt")):
            original = path.read_text(encoding="utf-8")
            updated = transform(path, target, original)
            if updated != original:
                count += 1
                if args.apply:
                    path.write_text(updated, encoding="utf-8")
            for key_source, english_source, _ in DECLARED.findall(updated):
                try:
                    dictionary[target + "." + json.loads(key_source)] = json.loads(english_source)
                except ValueError:
                    continue
    if args.export:
        args.export.write_text(json.dumps(dictionary, ensure_ascii=False, sort_keys=True, indent=2) + "\n",
                               encoding="utf-8")
    print(f"{len(dictionary)} built-in message keys; {count} files with safe migration candidates")


if __name__ == "__main__":
    main()
