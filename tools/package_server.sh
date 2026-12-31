#!/bin/sh
# Build the two standalone Linux distributions from the checked-out sources.
# Run on Linux with Go, GNU tar and sha256sum. The staging tree contains only
# named distribution files, so it cannot pick up a running garage or token.
set -eu
cd "$(dirname "$0")/.."
dest="$PWD/downloads"
mkdir -p "$dest"
temp=$(mktemp -d)
trap 'rm -rf -- "$temp"' EXIT
cd server
export CGO_ENABLED=0
go test -count=1 ./...
go vet ./...
for arch in amd64 arm64; do
    name="PitStop-server-linux-$arch"
    dir="$temp/$name"
    mkdir -p "$dir/deploy" "$dir/web"
    cp README.md go.mod main.go main_test.go storage.go measurements.go measurements_test.go vision.go Dockerfile .dockerignore compose.yaml "$dir/"
    cp deploy/nginx.conf deploy/pitstop.service "$dir/deploy/"
    cp web/app.js web/messages.js web/index.html web/style.css web/icon.svg "$dir/web/"
    (cd "$dir" && GOOS=linux GOARCH="$arch" go build -buildvcs=false -trimpath -ldflags='-s -w' -o pitstop-server .)
    tar --sort=name --owner=0 --group=0 --numeric-owner --mtime=@0 \
        --mode='u+rwX,go+rX' -czf "$dest/$name.tar.gz" -C "$temp" "$name"
done
cd "$dest"
sha256sum PitStop-server-linux-amd64.tar.gz PitStop-server-linux-arm64.tar.gz > servers.sha256
sha256sum -c servers.sha256
