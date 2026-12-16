"""Helpers for the add-ons' apply scripts: copy the new files into the
Telegram-Android tree and change Telegram's own files only at exact anchors.

Every change is marked, so applying an add-on again changes nothing; an anchor
that is not found (Telegram changed that code) stops the build with a clear
message instead of building something half-patched. Standard library only.
"""
import os
import re
import shutil
import sys

ADDON = "addon"


def die(msg):
    print(f"\n[{ADDON}] XATO / ERROR: {msg}\n", file=sys.stderr)
    sys.exit(1)


def log(msg):
    print(f"[{ADDON}] {msg}")


def path(root, rel):
    p = os.path.join(root, rel)
    if not os.path.isfile(p):
        die(f"fayl topilmadi / file not found: {rel}  (Telegram-Android tuzilmasi o'zgarganmi?)")
    return p


def read(p):
    with open(p, encoding="utf-8") as f:
        return f.read()


def write(p, text):
    with open(p, "w", encoding="utf-8", newline="\n") as f:
        f.write(text)


def copy_files(src_dir, root):
    """Copies src_dir/<tree> over root/<tree> (new files of the add-on only)."""
    n = 0
    for base, _dirs, files in os.walk(src_dir):
        for name in files:
            s = os.path.join(base, name)
            rel = os.path.relpath(s, src_dir)
            d = os.path.join(root, rel)
            os.makedirs(os.path.dirname(d), exist_ok=True)
            shutil.copyfile(s, d)
            n += 1
    log(f"{n} ta fayl ko'chirildi / files copied")


def insert(root, rel, anchor, code, marker, where="after", count=1, flags=re.M):
    """Puts `code` right after (or before) every match of the regex `anchor`.
    The match must be found exactly `count` times (None: at least once).
    `code` may use {indent}: the leading whitespace of the anchor's line.
    `marker` (a unique text inside `code`) makes the change happen only once."""
    p = path(root, rel)
    text = read(p)
    if marker in text:
        log(f"{rel}: '{marker}' allaqachon bor / already applied")
        return
    found = list(re.finditer(anchor, text, flags))
    if not found:
        die(f"{rel}: anchor topilmadi / not found: {anchor!r}")
    if count is not None and len(found) != count:
        die(f"{rel}: anchor {count} marta kutilgan, {len(found)} marta topildi / expected {count}, found {len(found)}: {anchor!r}")
    for m in reversed(found):
        line_start = text.rfind("\n", 0, m.start()) + 1
        indent = re.match(r"[ \t]*", text[line_start:]).group()
        piece = code.replace("{indent}", indent)
        if where == "after":
            text = text[:m.end()] + piece + text[m.end():]
        else:
            text = text[:line_start] + piece + text[line_start:]
    if marker not in text:
        die(f"{rel}: marker '{marker}' kodda yo'q (add-on xatosi)")
    write(p, text)
    log(f"{rel}: {marker} ({len(found)})")


def set_attr_in_tag(root, rel, tag_regex, attr, value, required=True):
    """Sets attr="value" inside every opening tag matching tag_regex (e.g. r'<application\\b')."""
    p = path(root, rel)
    text = read(p)
    out, pos, n = [], 0, 0
    for m in re.finditer(tag_regex, text):
        end = text.find(">", m.start())
        if end < 0:
            die(f"{rel}: teg yopilmagan / unclosed tag at {m.start()}")
        tag = text[m.start():end]
        new = f'{attr}="{value}"'
        if re.search(rf'\b{re.escape(attr)}="[^"]*"', tag):
            tag = re.sub(rf'\b{re.escape(attr)}="[^"]*"', new, tag)
        else:
            tag = tag.rstrip("/").rstrip() + f"\n        {new}" + ("/" if tag.endswith("/") else "")
        out.append(text[pos:m.start()])
        out.append(tag)
        pos = end
        n += 1
    if n == 0:
        if required:
            die(f"{rel}: teg topilmadi / tag not found: {tag_regex}")
        return 0
    out.append(text[pos:])
    write(p, "".join(out))
    return n
