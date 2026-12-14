"""Converts Flowseal zapret-discord-youtube general*.bat (winws2) into nfqws2 argument files.

Output: one argument per line, placeholders @LUA@ @LISTS@ @BIN@ are replaced on the phone.
WinDivert options (--wf-*) are dropped, Game Filter profiles are dropped (disabled on the PC),
YouTube WS is expanded in ws-disorder mode (the mode used on the PC), between #ws-begin / #ws-end
marker lines: on the phone it is optional (off by default), see README.

The whole set is parsed and checked in memory first; files are written to a temporary directory and
swapped in only if every strategy converted cleanly, so a failed run never leaves a half-updated set.

Usage: python convert_strategies.py <flowseal dir> <out dir>
"""
import json
import os
import re
import shutil
import sys
import tempfile

WS_OPTIONS = ["--ipcache-hostname=1",
              "--lua-init=@@LUA@wssize-compensate.lua",
              "--lua-init=@@LUA@wssize-retry.lua"]
WS_PROFILE = ["--name=GooglevideoWS", "--filter-tcp=443", "--hostlist-domains=googlevideo.com",
              "--payload=all", "--in-range=-s1", "--lua-desync=wssize_first_retry",
              "--lua-desync=wssize_compensate", "--in-range=x", "--lua-desync=wssize:wsize=1:scale=1",
              "--payload=tls_client_hello", "--lua-desync=multidisorder:pos=1,midsld-1:ip_id=zero",
              "--new"]
KNOWN_VARS = {"%LUA%": "@LUA@", "%LISTS%": "@LISTS@", "%BIN%": "@BIN@"}


class ConvertError(Exception):
    pass


def tokenize(text, where):
    out, cur, quoted, has = [], [], False, False
    for ch in text:
        if ch == '"':
            quoted = not quoted
            has = True
        elif ch.isspace() and not quoted:
            if has or cur:
                out.append("".join(cur))
                cur, has = [], False
        else:
            cur.append(ch)
    if quoted:
        raise ConvertError(f"{where}: unbalanced quotes")
    if has or cur:
        out.append("".join(cur))
    return out


def command_text(path):
    """The winws2 command only: from `winws2.exe"` up to the first line that does not end with ^."""
    lines = open(path, encoding="utf-8", errors="replace").read().replace("\r", "").split("\n")
    start = next((i for i, l in enumerate(lines) if 'winws2.exe"' in l), None)
    if start is None:
        raise ConvertError(f"{path}: no winws2.exe command")
    parts = [lines[start].split('winws2.exe"', 1)[1]]
    i = start
    # cmd: a trailing ^ escapes the line break; an empty line right after it does not end the command
    while lines[i].rstrip().endswith("^") or (i > start and not lines[i].strip()):
        if lines[i].rstrip().endswith("^"):
            parts[-1] = parts[-1].rstrip()[:-1]
        i += 1
        if i >= len(lines):
            raise ConvertError(f"{path}: command continues past the end of file")
        parts.append(lines[i])
    return " ".join(parts)


def convert(path):
    args = []
    for t in tokenize(command_text(path), path):
        if t.startswith("--wf-"):
            continue
        if t == "%YoutubeWSOptions%":
            args += WS_OPTIONS
            continue
        if t == "%YoutubeWSProfile%":
            # optional on the phone (see README): zapert.sh drops this block unless YouTube WS is on
            args += ["#ws-begin"] + WS_PROFILE + ["#ws-end"]
            continue
        for var, ph in KNOWN_VARS.items():
            t = t.replace(var, ph)
        if not t.startswith("--") and not t.startswith("#ws-"):
            raise ConvertError(f"{path}: unexpected token {t!r}")
        args.append(t)
    # split into profiles on --new and drop Game Filter ones
    blocks, cur = [], []
    for a in args:
        if a == "--new":
            blocks.append(cur)
            cur = []
        else:
            cur.append(a)
    blocks.append(cur)
    blocks = [b for b in blocks if b and not any("%GameFilter" in a for a in b)]
    left = sorted({m for b in blocks for a in b for m in re.findall(r"%[^%\s]+%", a)})
    if left:
        raise ConvertError(f"{path}: unknown variables {left}")
    if not blocks:
        raise ConvertError(f"{path}: no profiles left")
    lines = []
    for i, b in enumerate(blocks):
        if i:
            lines += ["--new", ""]
        lines += b
    return lines


def main(src, dst):
    found = []
    for f in sorted(os.listdir(src)):
        m = re.fullmatch(r"general(?: \((.+)\))?\.bat", f)
        if m:
            label = m.group(1) or "GENERAL"
            sid = re.sub(r"[^a-z0-9]+", "_", label.lower()).strip("_")
            if not sid:
                raise ConvertError(f"{f}: name gives an empty id")
            found.append((f, label, sid))
    if not found:
        raise ConvertError(f"{src}: no general*.bat files")
    ids = [sid for _, _, sid in found]
    dup = sorted({i for i in ids if ids.count(i) > 1})
    if dup:
        raise ConvertError(f"id collision: {dup}")
    if "general" not in ids:
        raise ConvertError("general.bat (the base strategy) is missing")

    converted = [(f, label, sid, convert(os.path.join(src, f))) for f, label, sid in found]

    parent = os.path.dirname(os.path.abspath(dst))
    tmp = tempfile.mkdtemp(prefix=".strategies-", dir=parent)
    try:
        index = []
        for f, label, sid, lines in converted:
            with open(os.path.join(tmp, sid + ".txt"), "w", encoding="utf-8", newline="\n") as o:
                o.write(f"# {f} (Flowseal zapret-discord-youtube)\n" + "\n".join(lines) + "\n")
            index.append({"id": sid, "name": label, "args": sum(1 for l in lines if l.startswith("--"))})
        order = lambda e: (0 if e["id"] == "general" else 1,
                           [int(x) if x.isdigit() else x for x in re.split(r"(\d+)", e["id"])])
        index.sort(key=order)
        with open(os.path.join(tmp, "index.json"), "w", encoding="utf-8", newline="\n") as o:
            json.dump(index, o, ensure_ascii=False, indent=1)
        old = dst + ".old"
        shutil.rmtree(old, ignore_errors=True)
        if os.path.exists(dst):
            os.rename(dst, old)
        os.rename(tmp, dst)
        shutil.rmtree(old, ignore_errors=True)
    except BaseException:
        shutil.rmtree(tmp, ignore_errors=True)
        raise
    print(len(index), "strategies:", ", ".join(e["name"] for e in index))


if __name__ == "__main__":
    try:
        main(sys.argv[1], sys.argv[2])
    except ConvertError as e:
        sys.exit(f"error: {e}")
