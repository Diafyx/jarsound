#!/usr/bin/env bash
# Signs every file in target/release/staging and packs target/release/bundle.zip for Maven Central.
# It needs GPG_PRIVATE_KEY, and GPG_PASSPHRASE if the key has one.
set -euo pipefail

cd target/release
GNUPGHOME=$(mktemp -d)
export GNUPGHOME
trap 'gpgconf --kill all; rm -rf "$GNUPGHOME"' EXIT
gpg --batch --quiet --import <<< "$GPG_PRIVATE_KEY"

count=0
while IFS= read -r -d '' file; do
  # The checksums show that the file is the one that Maven wrote.
  [[ "$(sha1sum < "$file" | cut -d ' ' -f 1)" == "$(cat "$file.sha1")" ]] || { echo "::error::Wrong checksum: $file"; exit 1; }
  [[ -s "$file.md5" ]] || { echo "::error::No MD5 file: $file"; exit 1; }
  gpg --batch --yes --quiet --pinentry-mode loopback --passphrase-fd 3 --armor --detach-sign "$file" 3<<< "${GPG_PASSPHRASE:-}"
  gpg --batch --quiet --verify "$file.asc" "$file" 2> /dev/null
  count=$((count + 1))
done < <(find staging -type f \( -name '*.pom' -o -name '*.jar' \) -print0)
if [[ "$count" -ne 9 ]]; then
  echo "::error::Expected 9 files to sign, but found $count."
  exit 1
fi
rm -f bundle.zip
(cd staging && zip --quiet --recurse-paths ../bundle.zip io)
echo "Signed $count files."
