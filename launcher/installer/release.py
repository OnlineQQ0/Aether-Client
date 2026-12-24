"""Prepares a release: launcher/dist/release-<version>/ with what goes on the GitHub release page.

    python launcher/installer/release.py 2.13.0

Run it after `./gradlew build` and `./gradlew -p launcher jar` with the launcher's `version` set to the same number.
It puts the new jar into the packaged app (launcher/dist/Aether Launcher), builds the installer, and writes
update.json (version, the jar's address, size and sha256, the Java the jar needs) signed with the update key from
~/.aether-release/update-key.pk8. Installed launchers only accept updates that carry a valid signature.
"""
import hashlib, json, os, re, shutil, subprocess, sys, zipfile

REPO = 'OnlineQQ0/Aether-Client'
version = sys.argv[1]
here = os.path.dirname(os.path.abspath(__file__))
launcher = os.path.dirname(here)
jar = os.path.join(launcher, 'build', 'libs', 'aether-launcher.jar')
app = os.path.join(launcher, 'dist', 'Aether Launcher')
key = os.path.join(os.path.expanduser('~'), '.aether-release', 'update-key.pk8')
java = os.path.join(launcher, 'build', 'runtime', 'bin', 'java.exe')
out = os.path.join(launcher, 'dist', 'release-' + version)

with zipfile.ZipFile(jar) as z:
    manifest = z.read('META-INF/MANIFEST.MF').decode()
built = re.search(r'Implementation-Version: (\S+)', manifest)
assert built and built.group(1) == version, 'the launcher jar is %s, not %s: set version in launcher/build.gradle and rebuild' % (built and built.group(1), version)
changes = json.load(open(os.path.join(launcher, 'src', 'main', 'resources', 'changes.json'), encoding='utf-8'))
news = next((entry['en'] for entry in changes if entry['version'] == version), None)
assert news, 'changes.json says nothing about ' + version
assert os.path.isfile(key), 'no update key at ' + key
runtime = re.search(r'JAVA_VERSION="([^"]+)"', open(os.path.join(launcher, 'build', 'runtime', 'release')).read()).group(1)

# the packaged app gets the new jar and reports the new version
shutil.copyfile(jar, os.path.join(app, 'app', 'aether-launcher.jar'))
cfg = os.path.join(app, 'app', 'Aether Launcher.cfg')
text = open(cfg, encoding='utf-8').read()
text = re.sub(r'-Djpackage\.app-version=\S+', '-Djpackage.app-version=' + version, text)
# the same options the launcher adds to an app it finds without them (Launcher.packageOptions)
for option in ('-XX:SharedArchiveFile=$APPDIR\\launcher.jsa', '-XX:+AutoCreateSharedArchive', '-XX:+UseSerialGC', '-Xmx768m'):
    if option not in text:
        text = text.rstrip() + '\njava-options=' + option + '\n'
open(cfg, 'w', encoding='utf-8').write(text)

subprocess.run([sys.executable, os.path.join(here, 'build_installer.py'), version], check=True)

shutil.rmtree(out, ignore_errors=True)
os.makedirs(out)
shutil.copyfile(jar, os.path.join(out, 'aether-launcher.jar'))
setup = 'AetherLauncherSetup-%s.exe' % version
shutil.copyfile(os.path.join(launcher, 'dist', setup), os.path.join(out, setup))
data = open(jar, 'rb').read()
update = {
    'version': version,
    'jar': {
        'url': 'https://github.com/%s/releases/download/v%s/aether-launcher.jar' % (REPO, version),
        'sha256': hashlib.sha256(data).hexdigest(),
        'size': len(data),
    },
    'runtime': runtime,
    'page': 'https://github.com/%s/releases/tag/v%s' % (REPO, version),
}
with open(os.path.join(out, 'update.json'), 'w', encoding='utf-8', newline='\n') as f:
    json.dump(update, f, indent=2)
subprocess.run([java, os.path.join(here, 'Sign.java'), 'sign', key, os.path.join(out, 'update.json')], check=True)

print(out)
for name in sorted(os.listdir(out)):
    print('  %-34s %8.1f MB' % (name, os.path.getsize(os.path.join(out, name)) / 1e6))
notes = os.path.join(launcher, 'dist', 'release-%s.md' % version)
with open(notes, 'w', encoding='utf-8', newline='\n') as f:
    f.write(''.join('- %s\n' % line for line in news))
print('\ngh release create v%s --repo %s --title "Aether %s" --notes-file "%s" "%s"' % (version, REPO, version, notes, '" "'.join(os.path.join(out, n) for n in sorted(os.listdir(out)))))
