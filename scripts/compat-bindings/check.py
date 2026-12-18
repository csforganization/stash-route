#!/usr/bin/env python3
"""Check pinned optional Fabric mods against one Gradle-built game target (Linux)."""
import argparse
import concurrent.futures
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import urllib.request
from urllib.parse import urlsplit
from zipfile import ZipFile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
LIMIT = 64 * 1024 * 1024
ALLOWED = {"cdn.modrinth.com", "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"}


def verify_url(url):
    u = urlsplit(url)
    if u.scheme != "https" or u.hostname not in ALLOWED or u.username or u.password or u.port not in (None, 443):
        raise ValueError(f"Refused download from {u.hostname}")
    if u.hostname == "github.com" and not u.path.startswith("/MoRanpcy/quickshulker/releases/download/"):
        raise ValueError("Refused unrecognized GitHub release path")


class OfficialRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        verify_url(newurl)
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def fetch(key, spec, temp):
    verify_url(spec["url"])
    path = temp / f"{key}.jar"
    req = urllib.request.Request(spec["url"], headers={"User-Agent": "StashRoute-binding-probe/1"})
    with urllib.request.build_opener(OfficialRedirect()).open(req, timeout=45) as stream:
        with path.open("xb") as file:
            digest = hashlib.sha256()
            while block := stream.read(65536):
                if file.tell() + len(block) > LIMIT:
                    raise ValueError(f"Oversize asset: {key}")
                digest.update(block)
                file.write(block)
    if digest.hexdigest() != spec["sha256"]:
        raise ValueError(f"Digest mismatch: {key}")
    with ZipFile(path) as jar:
        meta = json.loads(jar.read("fabric.mod.json"))
        if (meta["id"], meta["version"]) != (spec["id"], spec["version"]):
            raise ValueError(f"Fabric metadata mismatch: {key}")
        # Fabric makes these nested jars visible at runtime. Never extract archive paths:
        # use digest filenames, which also let us deduplicate identical nested libraries.
        children = []
        for nested in meta.get("jars", []):
            entry = jar.getinfo(nested["file"])
            if entry.file_size > LIMIT:
                raise ValueError(f"Oversize nested dependency: {key}")
            data = jar.read(entry)
            child = temp / f"{key}-nested-{hashlib.sha256(data).hexdigest()}.jar"
            child.write_bytes(data)
            children.append(child)
    return key, (path, children)


def probe(inputs, subject, fetched, keys, game, expected):
    # No inherited environment, user home, project checkout, display, network or writable host mount.
    cmd = ["bwrap", "--unshare-all", "--die-with-parent", "--new-session", "--clearenv", "--proc", "/proc",
           "--dev", "/dev", "--tmpfs", "/tmp", "--chdir", "/tmp", "--setenv", "HOME", "/tmp",
           "--ro-bind", "/usr/lib", "/usr/lib", "--ro-bind", "/lib", "/lib", "--ro-bind-try", "/lib64", "/lib64",
           "--ro-bind-try", "/etc/ld.so.cache", "/etc/ld.so.cache", "--ro-bind", inputs["java"], "/jdk",
           "--ro-bind", str(subject), "/subject.jar", "--ro-bind", str(HERE / "BindingProbe.java"), "/BindingProbe.java"]
    cp = ["/subject.jar"]
    for i, path in enumerate(inputs["classpath"]):
        dest = f"/cp/{i}.jar"
        cmd.extend(["--ro-bind", path, dest]); cp.append(dest)
    main = []
    seen = set()
    for k in keys:
        jar, children = fetched[k]
        dest = f"/mods/{k}.jar"
        cmd.extend(["--ro-bind", str(jar), dest]); cp.append(dest); main.append(dest)
        for child in children:
            digest = child.stem.rsplit("-", 1)[1]
            if digest not in seen:
                dest = f"/nested/{digest}.jar"
                cmd.extend(["--ro-bind", str(child), dest]); cp.append(dest); seen.add(digest)
    subprocess.run(cmd + ["/jdk/bin/java", "-Xmx512m", "-cp", os.pathsep.join(cp), "/BindingProbe.java",
                          game, expected, *main], check=True, timeout=90)


def main():
    fixtures = json.loads((HERE / "fixtures.json").read_text())
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--game", required=True, choices=fixtures["games"])
    parser.add_argument("--jar", type=Path, help="test this finished family JAR; do not build another")
    args = parser.parse_args()
    game = args.game
    if not shutil.which("bwrap"):
        parser.error("bubblewrap is required; will not run third-party classes outside the sandbox")
    with tempfile.TemporaryDirectory(prefix="stashroute-compat-bindings-") as directory:
        temp = Path(directory)
        out = temp / "inputs.json"
        gradle = ["bash", str(ROOT / "gradlew"), "--console=plain", "-I", str(HERE / "inputs.gradle"),
                  f"-Pminecraft_version={game}"]
        if args.jar is None:
            location = temp / "subject.txt"
            subprocess.run(gradle + [f"-PcompatBindingSubject={location}", "writeCompatBindingSubject"], cwd=ROOT, check=True)
            subject = Path(location.read_text())
        else:
            subject = args.jar
        subject = subject.resolve(strict=True)
        subprocess.run([sys.executable, str(ROOT / "scripts/release/check-compatibility.py"), "--inspect", game, str(subject)], check=True)
        print(f"{game} binding subject: {subject.name} sha256={hashlib.sha256(subject.read_bytes()).hexdigest()}", flush=True)
        subprocess.run(gradle + ["-PexactRuntime=true", f"-PcompatBindingInputs={out}", "writeCompatBindingInputs"], cwd=ROOT, check=True)
        inputs = json.loads(out.read_text())
        family = fixtures["games"][game]
        profiles = dict(fixtures["profiles"][family])
        no_quick = 'quickshulker' in fixtures.get('unavailable', {}).get(family, [])
        neg = fixtures["negativeQuickShulker"].get(game)
        if neg:
            profiles["same-ID negative"] = [neg if fixtures["assets"][k]["id"] == "quickshulker" else k for k in profiles["recent"]]
        keys = sorted({k for group in profiles.values() for k in group})
        with concurrent.futures.ThreadPoolExecutor(max_workers=5) as pool:
            fetched = dict(pool.map(lambda k: fetch(k, fixtures["assets"][k], temp), keys))
        for profile, group in profiles.items():
            print(f"{game} {profile}: " + ", ".join(fixtures["assets"][k]["id"] + "=" + fixtures["assets"][k]["version"] for k in group), flush=True)
            has_quick = any(fixtures['assets'][k]['id'] == 'quickshulker' for k in group)
            if has_quick == no_quick:
                raise ValueError(f'{game} {profile}: Quick Shulker availability disagrees with profile')
            expected = 'absent' if no_quick else ('rejected' if neg in group else 'bound')
            probe(inputs, subject, fetched, group, game, expected)


if __name__ == "__main__":
    main()
