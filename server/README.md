# PitStop personal server

PitStop works without this server. Run one instance for one private garage. The Android app can preview and reconcile two copies of a logbook, including recordings. You can also browse the latest server copy and export a JSON backup from a browser. The same access token can read and replace the whole garage. Share it only with trusted devices.

The server holds the logbook in **readable JSON** on disk. Use private storage and encrypted backups. A new copy saves the previous version in `history/`, keeping the five most recent snapshots. Deleting a record on a phone takes effect remotely after sync and older snapshots may still contain it.

## Upgrading an existing server

Back up the phone and the private server directory first. Stop the service, replace the binary, then restart it with its existing data directory and token. Skip `-init` on an existing installation. For Docker, rebuild with the updated sources and keep the same persistent volume. Check `/pitstop/healthz` before syncing.

Update the server and each phone that shares the garage **before syncing new OBD recordings from 1.7.2**. The server still accepts older logs. An older server may return HTTP 422 when an OBD recording includes one of the new measurements. Upgrade the server, keep the same private data directory, then preview and apply the sync again. In-app updates use GitHub directly and only update the phone.

Version 1.7.2 accepts optional temperatures in degrees Celsius in each recorded `filter` object. `preCatInC` and `preCatOutC` refer to the pre-catalyst, `deNoxC` to the DeNOx sensor and `egt1C` through `egt4C` to the numbered bank 1 sensors. The separate DPF fields keep their original meaning. `sootLittleEndian` records the selected byte order for a soot measurement. Missing sensors stay absent. See the [Grandland profile](https://github.com/Panizzutti/PitStop/blob/main/docs/Grandland.md).

A liquid top-up may include `tankAfterL`, the total in litres after refuelling. For a mixed purchase, the last product carries the final reading. The logbook shows this value with the vehicle’s display units. An imported row can retain its original numeric `fuelioType`. Both values are optional.

The schema keeps `drives` for recordings. Sources `BT`, `BLE` and `WIFI` can include optional `filter`, `lifetime` and cumulative `motion` values. `ODO` records have a timestamp, an odometer in kilometres and optionally a fuel total associated with one full tank. `GPS` samples contain timestamps and cumulative distances. The server rejects GPS samples containing coordinates. Synced fill-ups may identify the station. The web viewer separates mileage checkpoints from the latest diagnostic session. Open the Android app for calculations and history.

## Private copies and recovery

- **One phone** · Choose **More → Save a backup** and a private destination you control. The resulting JSON is readable. Keep one copy away from the phone. For a replacement phone, use **More → Import & export → Restore from JSON**, review the vehicle names and counts, then confirm. Restoring replaces the local garage.
- **Your server** · Set up the service below, connect the app and confirm a sync. Open the authenticated web dashboard and export a copy of the complete garage. On a replacement phone you can import that file directly. If you connect a new phone to an existing garage, review the direction and counts before applying any changes.
- **Coverage** · The garage includes vehicles, fill-ups, expenses, odometer entries, cumulative GPS distances and OBD recordings. The UN sighting log has its own export in the app. Photos, pending stops, saved station coordinates, route traces, moments, model files, preferences and credentials stay outside the garage. Keep the token and backups out of the public code directory.

## Linux and Nginx

For an existing Linux machine choose [x86-64 / amd64](https://raw.githubusercontent.com/Panizzutti/PitStop/main/downloads/PitStop-server-linux-amd64.tar.gz) or [ARM64 / aarch64](https://raw.githubusercontent.com/Panizzutti/PitStop/main/downloads/PitStop-server-linux-arm64.tar.gz). Check your download against [servers.sha256](https://raw.githubusercontent.com/Panizzutti/PitStop/main/downloads/servers.sha256). Extract the archive and open its directory. It includes the executable, source, Nginx configuration and user service.

```sh
# Example for x86-64. Replace amd64 with arm64 for a 64-bit ARM processor.
sha256sum --ignore-missing -c servers.sha256
tar -xzf PitStop-server-linux-amd64.tar.gz
cd PitStop-server-linux-amd64
```

When building from source, use Go 1.24 or newer from the server directory. The web files are embedded. With a prebuilt archive, skip both Go commands.

```sh
go test ./...
CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o pitstop-server .
install -D -m 755 pitstop-server "$HOME/.local/bin/pitstop-server"
install -d -m 700 "$HOME/.local/share/pitstop"
"$HOME/.local/bin/pitstop-server" -dir "$HOME/.local/share/pitstop" -init
install -D -m 644 deploy/pitstop.service "$HOME/.config/systemd/user/pitstop.service"
systemctl --user daemon-reload
systemctl --user enable --now pitstop.service
```

Run `-init` only once. It creates a private `access.token` file and refuses to overwrite an existing one. Transfer its contents privately to your phone, for example through a password manager. Keep it out of URLs, shell history, screenshots, logs and Git. The process reads the token at startup. To rotate it, stop the service, move the old file to private storage, run `-init`, restart and update clients. The unit runs under the user manager and needs an active user session or lingering.

1. Put the two locations from [deploy/nginx.conf](deploy/nginx.conf) inside an existing HTTPS `server` block with a certificate trusted by your phone. The provided include strips `/pitstop/` and forwards to loopback port 8787. Keep gzip and response transformations off there to preserve strong ETags.
2. Have the Nginx administrator run `nginx -t` before reloading. Keep the upstream private. Do not log request bodies, authorization headers or query strings.
3. Check `https://garage.example/pitstop/healthz` using your host. It must return `ok`. Open `https://garage.example/pitstop/` to use the web viewer.
4. In Android, go to **More → Personal server** or **Altro → Server personale**. Use the same HTTPS base address with `/pitstop/` and the private access token. Preview the changes, choose a side for conflicts and confirm. Do not append `api/v1`. On Android 17, grant local network access for LAN hosts when needed.

The web viewer follows the browser’s language preferences and falls back to English. Select **English** or **Italiano** in the header to change the language for the current page. The station filter stays selected while you change languages. The interface and its translations are included in the server binary. The UN sighting log stays on the phone.

In the web dashboard, use **Logbook → Station** to view the purchases from one linked station for the selected vehicle. The filter uses the saved ID. A diesel and HVO pair with a shared stop ID counts as one visit. Older entries without a stop ID count individually. The table shows spending at that location and marks incomplete totals. The vehicle summary, chart and backup remain unfiltered. The filter stays in the current page and clears when you lock the dashboard.

Station names and IDs can reveal where you stopped. Keep the garage and exported files private. References to Android camera photos and coordinates of private stations stay on the phone.

Android saves the token using a key held by Android Keystore. The browser does not write the token to its own persistent storage. Use **Lock** on a shared browser. Sync is manual. A changed server version or local edit invalidates a preview. Refresh and check it again. Keep one independent backup before merging or restoring.

## Optional OpenAI photo reading

Leave `OPENAI_API_KEY_FILE` unset for a local-only scanner. To enable the [OpenAI Responses API](https://developers.openai.com/api/docs/guides/images-vision), put an API key in a private file outside the repository. Set its permissions to `0600` and allow only the service user to read it. An API account with billing is required. Set usage limits on that account. The server allows two concurrent requests and ten attempts per minute per process.

In `systemctl --user edit pitstop.service`, set the path and optionally the model. The default is [GPT-6 Luna](https://developers.openai.com/api/docs/models/gpt-6-luna) with reasoning disabled for short transcription tasks. If you have an older configuration, remove the previous model override or update it following the [API deprecation schedule](https://developers.openai.com/api/docs/deprecations).

```ini
[Service]
Environment=OPENAI_API_KEY_FILE=%h/.local/share/pitstop/openai.key
Environment=OPENAI_MODEL=gpt-6-luna
```

Restart the unit after editing. Choose a [model with image inputs and structured outputs](https://developers.openai.com/api/docs/models/gpt-6-luna). The Android app asks for each photo. It decodes the selected image, scales it, strips metadata by JPEG re-encoding and sends the **visible contents** to your server, then to OpenAI. Crop private details first. The server uses `store: false` and does not save images. Provider [data controls](https://developers.openai.com/api/docs/guides/your-data) still apply. The automatic stop detector never calls this endpoint. Cloud failure falls back to local recognition.

## Alternative container setup

This uses [compose.yaml](compose.yaml) with an unprivileged user, a read-only container and a private host directory. Run this **instead of** the systemd unit. Export the same three non-secret variables for subsequent Compose commands.

```sh
export PITSTOP_UID="$(id -u)" PITSTOP_GID="$(id -g)"
export PITSTOP_STATE="$HOME/.local/share/pitstop"
install -d -m 700 "$PITSTOP_STATE"
docker compose build
docker compose run --rm garage -init
docker compose up -d
```

Skip the initialization command when reusing an existing data directory. Only the loopback port is published. Configure Nginx as above.

## Protocol and recovery

All API calls use an `Authorization` bearer header. Query strings are rejected. The health check and static UI contain no garage data.

| Route relative to base | Request | Result |
| --- | --- | --- |
| `healthz` | GET | Process health |
| `api/v1/book` | GET, HEAD | Schema 1 JSON and a quoted SHA-256 ETag |
| `api/v1/book` | PUT `application/json`, `If-Match` from GET | 204 with the next ETag. 412 on concurrent change, 428 without the precondition, 422 on invalid data |
| `api/v1/scan/receipt` | POST `image/jpeg` | Receipt or pump fields, 503 when disabled |
| `api/v1/scan/odometer` | POST `image/jpeg` | Odometer fields, 503 when disabled |

Logbooks are limited to 32 MiB for sync, JPEGs to 6 MiB and 4096 pixels per side. The server only loads a recognized schema on startup. To restore, stop the service, preserve the current private data directory, copy a reviewed snapshot into `book.json` with mode `0600`, restart, and preview sync on each phone. There is no distributed lock between separate server processes. Never point two instances at the same directory.
