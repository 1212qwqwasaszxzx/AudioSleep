#!/usr/bin/env bash
# Reproducible CLI setup for the Codex Linux workspace. No production signing keys.
set -euo pipefail
mkdir -p /workspace/toolchains/downloads
python3 - <<'PY'
import hashlib, os, pathlib, subprocess, tarfile, urllib.parse, zipfile
base = pathlib.Path('/workspace/toolchains')
downloads = base / 'downloads'
jdks = sorted(base.glob('jdk-25*'))
if not any((p / 'bin/java').is_file() for p in jdks):
    url = 'https://download.oracle.com/java/25/latest/jdk-25_linux-x64_bin.tar.gz'
    archive = downloads / 'jdk25.tar.gz'
    checksum = downloads / 'jdk25.sha256'
    subprocess.run(['curl', '-fL', '--retry', '2', url, '-o', str(archive)], check=True)
    subprocess.run(['curl', '-fsSL', url + '.sha256', '-o', str(checksum)], check=True)
    expected = checksum.read_text().strip().split()[0]
    assert hashlib.sha256(archive.read_bytes()).hexdigest() == expected, 'JDK checksum mismatch'
    with tarfile.open(archive) as t:
        t.extractall(base, filter='data')
jdk = next(p for p in sorted(base.glob('jdk-25*')) if (p / 'bin/java').is_file())
sdk = base / 'sdk'
tools = sdk / 'cmdline-tools/stable'
if not (tools / 'bin/sdkmanager').is_file():
    archive = downloads / 'cmdtools19.zip'
    subprocess.run(['curl', '-fL', '--retry', '2',
        'https://dl.google.com/android/repository/commandlinetools-linux-13114758_latest.zip',
        '-o', str(archive)], check=True)
    assert hashlib.sha256(archive.read_bytes()).hexdigest() == '7ec965280a073311c339e571cd5de778b9975026cfcbe79f2b1cdcb1e15317ee', 'SDK tools checksum mismatch'
    staging = base / 'sdk-tools-extract'
    with zipfile.ZipFile(archive) as z:
        z.extractall(staging)
    tools.parent.mkdir(parents=True, exist_ok=True)
    (staging / 'cmdline-tools').rename(tools)
    for executable in (tools / 'bin').iterdir():
        executable.chmod(0o755)
proxy = urllib.parse.urlparse(os.environ.get('HTTPS_PROXY', ''))
props = f'org.gradle.java.installations.paths={jdk}\norg.gradle.java.installations.auto-download=false\n'
opts = []
trust = pathlib.Path('/etc/ssl/certs/java/cacerts')
if trust.exists():
    props += f'systemProp.javax.net.ssl.trustStore={trust}\n'
    opts += [f'-Djavax.net.ssl.trustStore={trust}']
for scheme in ('http', 'https'):
    if proxy.hostname:
        props += f'systemProp.{scheme}.proxyHost={proxy.hostname}\nsystemProp.{scheme}.proxyPort={proxy.port or 80}\n'
        opts += [f'-D{scheme}.proxyHost={proxy.hostname}', f'-D{scheme}.proxyPort={proxy.port or 80}']
(base / 'gradle').mkdir(exist_ok=True)
(base / 'gradle/gradle.properties').write_text(props)
(base / 'activate.sh').write_text(f'export JAVA_HOME={jdk}\nexport ANDROID_HOME={sdk}\n'
    f'export ANDROID_USER_HOME={base}/android-user\nexport GRADLE_USER_HOME={base}/gradle\n'
    'export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"\n')
env = os.environ.copy()
env.update(JAVA_HOME=str(jdk), ANDROID_USER_HOME=str(base / 'android-user'), JAVA_TOOL_OPTIONS=' '.join(opts))
# Package metadata/checksums and TLS verification stay enabled. Licenses are accepted for development.
subprocess.run([str(tools / 'bin/sdkmanager'), '--sdk_root=' + str(sdk),
    'platforms;android-37.0', 'build-tools;36.0.0', 'platform-tools'],
    input=('y\n' * 100).encode(), env=env, check=True)
PY
