#!/bin/bash
# Build native application images, independent of the live Compose project.
set -euo pipefail
cd "$(dirname "$0")/.."
export DF_RELEASE=${1:?Supply a vMAJOR.MINOR.PATCH tag}
[[ "$DF_RELEASE" =~ ^v[0-9]+\.[0-9]+\.[0-9]+$ ]] || exit 2
case "$(docker info --format '{{.Architecture}}')" in
  aarch64|arm64) arch=arm64 ;;
  x86_64|amd64) arch=amd64 ;;
  *) echo 'Expected an ARM64 or amd64 Docker engine' >&2; exit 1 ;;
esac
directory="$PWD/target/releases"
mkdir -p "$directory"
archive="diagramforge-${DF_RELEASE}-linux-${arch}.tar.gz"
test ! -e "$directory/$archive" || { echo 'Release file already exists' >&2; exit 1; }
docker compose -f docker-compose.yml -f docker-compose.cloud.yml -p df-package build
images=()
for service in frontend api-gateway architecture-service ai-orchestration-service knowledge-service
do
  image="diagramforge/$service:$DF_RELEASE"
  test "$(docker image inspect --format '{{.Os}}/{{.Architecture}}' "$image")" = "linux/$arch"
  images+=("$image")
done
cd "$directory"
docker image save "${images[@]}" | gzip -1 > "$archive.partial"
test "$(wc -c < "$archive.partial")" -lt 2147483648
mv "$archive.partial" "$archive"
if command -v sha256sum >/dev/null; then
  sha256sum "$archive" > "$archive.sha256"
else
  shasum -a 256 "$archive" > "$archive.sha256"
fi
echo "Created $directory/$archive"
