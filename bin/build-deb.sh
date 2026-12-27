#!/bin/sh
# Builds the Debian package of Scriniarius from the war of the profile "debian":
#
#   mvn install -Pdebian           # scriniarius/target/scriniarius-<pom version>-app.war with H2
#   bin/build-deb.sh [version]     # target/scriniarius_<version>_all.deb
#
# Without a version argument: the tag vX.Y.Z on HEAD gives X.Y.Z and must be the version of pom.xml,
# otherwise the app's version from pom.xml with the commit (1.0.0~git20261207185012.49aef02 for
# 1.0.0-SNAPSHOT). The package runs the war in Debian's Tomcat 10 (packaging/debian, doc/debian.md).
set -e

ROOT=$(cd "$(dirname "$0")/.." && pwd)
SRC="$ROOT/packaging/debian"
OUT="$ROOT/target"
POM_VERSION=$(grep -m1 -A1 '<artifactId>scriniarius-build</artifactId>' "$ROOT/pom.xml" \
	| sed -n 's:.*<version>\(.*\)</version>.*:\1:p')
if [ -z "$POM_VERSION" ]; then
	echo "No version of the artifact scriniarius-build in $ROOT/pom.xml" >&2
	exit 1
fi
WAR="$ROOT/scriniarius/target/scriniarius-$POM_VERSION-app.war"

if [ ! -f "$WAR" ]; then
	echo "Missing $WAR: build it with mvn install -Pdebian" >&2
	exit 1
fi
LIST=$(unzip -Z1 "$WAR")
if ! echo "$LIST" | grep -qx 'WEB-INF/lib/h2.jar'; then
	echo "$WAR is not the war of the profile debian (no H2 driver): mvn install -Pdebian" >&2
	exit 1
fi

# The configuration of the war: the deploy aspect debian and nothing of a development start (the
# H2 of ./tmp, the developer's secrets folder, the debug switches, the dump of missing resources).
META=$(unzip -p "$WAR" WEB-INF/conf/metaConf.txt | tr -d '\r')
for name in db-h2.xml scriniarius.backup.xml; do
	if ! echo "$META" | grep -qx "$name"; then
		echo "$WAR: WEB-INF/conf/metaConf.txt does not list $name (deploy aspect debian): mvn install -Pdebian" >&2
		exit 1
	fi
done
if echo "$META" | grep -E '^(devel-.*|enable-debug\.xml|db-jndi\.xml)$'; then
	echo "$WAR: WEB-INF/conf/metaConf.txt lists the development or JNDI configuration above: mvn install -Pdebian" >&2
	exit 1
fi

# No private data: a developer's database, its backups, documents and settings never belong to the
# package (tmp/, tmp.bak-*, local-conf/, local.conf.xml, an H2 file, a PDF outside the engine's folders).
PRIVATE=$(echo "$LIST" | grep -E '(^|/)(fixtures|tmp|tmp\.bak-[^/]*|local-conf)/|\.(mv|trace|lock)\.db$|(^|/)(local\.conf|variables)\.(config\.xml|xml|properties)$' || true)
PRIVATE="$PRIVATE$(echo "$LIST" | grep -E '\.pdf$' | grep -vE '^(doc|html/pdfjs)/' || true)"
if [ -n "$PRIVATE" ]; then
	echo "$WAR contains files that must not be packaged:" >&2
	echo "$PRIVATE" >&2
	exit 1
fi

# The context descriptor the administrator edits (/etc/scriniarius/context.xml): well-formed as shipped and
# with every commented entry uncommented, no name twice, the paths of the package, no secret, and an
# entry, active or commented out, for every variable (alias) the app's own configuration defines.
python3 - "$SRC/context.xml" "$ROOT/scriniarius/src/main/webapp/WEB-INF" "$ROOT/scriniarius-webdav/src/main/webapp/WEB-INF" "$ROOT/scriniarius-webdav-view/src/main/webapp/WEB-INF" "$ROOT/scriniarius-sftp/src/main/webapp/WEB-INF" "$ROOT/scriniarius-mail/src/main/webapp/WEB-INF" "$ROOT/scriniarius-remember/src/main/webapp/WEB-INF" <<'END' >&2
import pathlib, re, sys
import xml.etree.ElementTree as ET

path, *web_infs = sys.argv[1:]
text = open(path, encoding="utf-8").read()
SECRET = re.compile(r"pass|api_key|token(?!s)|secret(?!s_dir$)")

def entries(xml, state):
    try:
        root = ET.fromstring(xml.encode("utf-8"))
    except ET.ParseError as ex:
        sys.exit(f"{path} is not well-formed ({state}): {ex}")
    return [(e.get("name"), e.get("value")) for e in root.iter("Environment")]

active = dict(entries(text, "as shipped"))
every = [name for name, _ in entries(
    re.sub(r"<!--\s*(<Environment\b.*?/>)\s*-->", r"\1", text, flags=re.S), "all entries uncommented")]
problems = [f"{name} occurs twice" for name in sorted({n for n in every if every.count(n) > 1})]
problems += [f"{name} is a secret" for name in every if SECRET.search(name)]
for name, value in {
    "tl_storage_path": "/var/lib/scriniarius",
    "h2_name": "/var/lib/scriniarius/h2;DB_CLOSE_ON_EXIT=FALSE",
    "tl_autoconf_dir": "/var/lib/scriniarius/autoconf",
    "tl_secrets_dir": "/var/lib/scriniarius/secrets",
    "tl_log_dir": "/var/log/scriniarius",
}.items():
    if active.get("tl/" + name) != value:
        problems.append(f"{name} is not set to {value}")
used = set()
for file in (f for web_inf in web_infs for f in pathlib.Path(web_inf).rglob("*.xml")):
    content = re.sub(r"<!--.*?-->", "", file.read_text(encoding="utf-8"), flags=re.S)
    used |= set(re.findall(r"\$\{env:(\w+)", content))
    # An alias without ${env:...} is set by its implicit name (engine article configuration-variables).
    for name, value in re.findall(r'<entry\s+name="%([^"%]+)%"\s+value="([^"]*)"', content):
        if "${env:" not in value:
            used.add("tl_" + re.sub(r"[^a-z0-9_]", "_", name.lower()))
if not used:
    problems.append("no variable found in the app's configuration: the check is out of date")
problems += [f"no entry for {name}, a variable of the app's configuration"
    for name in sorted(used) if not SECRET.search(name) and "tl/" + name not in every]
if problems:
    sys.exit("\n".join(f"{path}: {problem}" for problem in problems))
END

# The log directory is tl_log_dir of context.xml (checked above), which the engine's log viewer lists and the
# logging configuration writes to; the early log4j configuration and the systemd drop-in name it, too.
LOG_DIR=/var/log/scriniarius
if ! unzip -p "$WAR" WEB-INF/conf/logging/default.xml | grep -q '<Property name="dir">%LOG_PATH%</Property>' \
		|| ! unzip -p "$WAR" WEB-INF/classes/log4j2.xml | grep -q "<Property name=\"dir\">$LOG_DIR</Property>" \
		|| ! grep -q "^ReadWritePaths=.*$LOG_DIR/" "$SRC/tomcat10-scriniarius.conf"; then
	echo "$WAR: the log directory is not $LOG_DIR in logging/default.xml (%LOG_PATH%), log4j2.xml and tomcat10-scriniarius.conf" >&2
	exit 1
fi

VERSION="$1"
if [ -z "$VERSION" ]; then
	TAG=$(git -C "$ROOT" describe --tags --exact-match --match 'v[0-9]*' 2>/dev/null || true)
	if [ -n "$TAG" ]; then
		VERSION=${TAG#v}
		# A release is built from the commit whose pom.xml has the released version (doc/debian.md
		# "Releasing"): the war names it in its version information.
		if [ "$POM_VERSION" != "$VERSION" ]; then
			echo "The tag $TAG is on a commit whose pom.xml has the version $POM_VERSION, not $VERSION" >&2
			exit 1
		fi
	else
		# The commit time in UTC, to the second: two snapshots of one day are ordered by it, not by
		# the hash.
		COMMIT=$(TZ=UTC0 git -C "$ROOT" log -1 --format='%cd.%h' --date=format-local:%Y%m%d%H%M%S)
		VERSION="${POM_VERSION%-SNAPSHOT}~git$COMMIT"
	fi
fi

STAGE="$OUT/deb"
rm -rf "$STAGE"
install -d "$STAGE/DEBIAN"
install -D -m 0644 "$WAR" "$STAGE/usr/share/scriniarius/scriniarius.war"
install -D -m 0644 "$SRC/nginx-scriniarius.conf" "$STAGE/usr/share/doc/scriniarius/nginx-scriniarius.conf"
install -D -m 0644 "$SRC/apache-scriniarius.conf" "$STAGE/usr/share/doc/scriniarius/apache-scriniarius.conf"
install -D -m 0644 "$SRC/copyright" "$STAGE/usr/share/doc/scriniarius/copyright"
# The changelog of the package names its version; what changed is in the notes of the GitHub release.
{
	echo "scriniarius ($VERSION) stable; urgency=medium"
	echo
	echo "  * Release notes: https://github.com/haumacher/scriniarius/releases"
	echo
	echo " -- Bernhard Haumacher <haui@haumacher.de>  $(git -C "$ROOT" log -1 --format=%cD)"
} | gzip -9 -n > "$STAGE/usr/share/doc/scriniarius/changelog.gz"
chmod 0644 "$STAGE/usr/share/doc/scriniarius/changelog.gz"
install -D -m 0644 "$SRC/tomcat10-scriniarius.conf" "$STAGE/usr/lib/systemd/system/tomcat10.service.d/scriniarius.conf"
# The settings: a conffile (dpkg asks at an upgrade when the administrator changed it). Tomcat reads it
# through the link postinst creates; it holds no secret.
install -D -m 0644 "$SRC/context.xml" "$STAGE/etc/scriniarius/context.xml"
echo /etc/scriniarius/context.xml > "$STAGE/DEBIAN/conffiles"
install -m 0755 "$SRC/preinst" "$SRC/postinst" "$SRC/prerm" "$SRC/postrm" "$STAGE/DEBIAN/"
SIZE=$(du -sk --exclude=DEBIAN "$STAGE" | cut -f1)
sed -e "s/@VERSION@/$VERSION/" -e "s/@SIZE@/$SIZE/" "$SRC/control" > "$STAGE/DEBIAN/control"

DEB="$OUT/scriniarius_${VERSION}_all.deb"
dpkg-deb --root-owner-group -Zgzip --build "$STAGE" "$DEB" >&2
echo "$DEB"
