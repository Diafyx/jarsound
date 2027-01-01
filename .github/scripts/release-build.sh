#!/usr/bin/env bash
# Builds and tests a release, and puts its files into target/release. It needs no secrets.
# RELEASE_TAG is the version tag. If it is empty, this is a trial, and -SNAPSHOT is cut off the version.
set -euo pipefail

poms=(pom.xml core/pom.xml maven-plugin/pom.xml)
if [[ -z "${RELEASE_TAG:-}" ]]; then
  sed -i 's|-SNAPSHOT</version>|</version>|' "${poms[@]}"
fi
version=$(sed -n 's|^  <version>\(.*\)</version>$|\1|p' pom.xml)
if [[ -n "${RELEASE_TAG:-}" && "$RELEASE_TAG" != "v$version" || "$version" == *-SNAPSHOT ]]; then
  echo "::error::The tag is '$RELEASE_TAG', but pom.xml has version '$version'."
  exit 1
fi

out=$PWD/target/release
rm -rf "$out"
mkdir -p "$out"
awk -v head="## $version" '$0 == head { on = 1; next } /^## / { on = 0 } on' CHANGELOG.md > "$out/notes.md"
if ! grep -q '[^[:space:]]' "$out/notes.md"; then
  echo "::error::CHANGELOG.md has no text under '## $version'."
  exit 1
fi

"${MVN:-mvn}" --batch-mode --no-transfer-progress -Prelease deploy "-DaltDeploymentRepository=release::file://$out/staging"

# Maven Central makes its own metadata files.
find "$out/staging" -name 'maven-metadata*' -delete
expected=$(
  for name in jarsound-parent jarsound jarsound-maven-plugin; do
    path="io/github/diafyx/$name/$version/$name-$version"
    echo "$path.pom"
    if [[ "$name" != jarsound-parent ]]; then
      printf '%s\n' "$path.jar" "$path-sources.jar" "$path-javadoc.jar"
    fi
  done | sort
)
found=$(cd "$out/staging" && find io -type f ! -name '*.md5' ! -name '*.sha1' | sort)
if [[ "$found" != "$expected" ]]; then
  echo "::error::The release does not have the expected files."
  diff <(echo "$expected") <(echo "$found") || true
  exit 1
fi

# jarsound checks its own JARs with the finished program.
base=$out/staging/io/github/diafyx
cp "$base/jarsound/$version/jarsound-$version.jar" "$out/"
if [[ "$(java -jar "$out/jarsound-$version.jar" --version)" != "jarsound $version" ]]; then
  echo "::error::The program does not show version $version."
  exit 1
fi
java -jar "$out/jarsound-$version.jar" "$base/jarsound/$version/jarsound-$version.jar" "$base/jarsound-maven-plugin/$version/jarsound-maven-plugin-$version.jar"
(cd "$out" && sha256sum "jarsound-$version.jar" > SHA256SUMS)
echo "Release files for $version are ready."
