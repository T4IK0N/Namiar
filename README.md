# Namiar

**Self-hosted, battery-friendly location sharing for your family and friends.** A Life360-style Android app with a tiny server you run yourself. Free maps, no ads, no tracking, no third-party cloud.

[Polski](README-pl.md) · English
## Features

- **Live map of your circle**: see where everyone is, how fast they are moving, how fresh the data is and their battery level.
- **Circles with invite codes**: create a group, share a short code (or the share sheet), and people join in seconds. No accounts, no passwords.
- **Speed and movement state**: speed comes straight from the GNSS chip (Doppler), shown as standing / moving / driving.
- **Built for battery life**: GPS is off while you stand still, and the app is woken only when you actually leave (see [How it saves battery](#how-it-saves-battery)).
- **Fully free and self-hosted**: your server, your database. Maps come from [OpenFreeMap](https://openfreemap.org) via [MapLibre](https://maplibre.org), with no API key.
- **Light and dark theme**, Polish UI texts.
- **Kotlin Multiplatform ready**: shared protocol, client and battery policy so an iOS app can reuse them.

## How it saves battery

Battery life is the main design goal. The whole policy lives in one platform-independent object (`TrackingPolicy` in the `shared` module) and the Android service only translates it into location requests.

| Situation | GPS priority | Interval | Min. distance |
|---|---|---|---|
| Driving (> ~20 km/h) | High accuracy | 4 s | 25 m |
| Walking | Balanced power | 10 s | 10 m |
| Slow / still | Balanced power | 20 s (60 s without background permission) | 15 m |
| **Standing still for 3 min** | **GPS off**, 100 m geofence | none | none |

More tricks:

- **Idle = zero GPS.** After 3 minutes within a 40 m radius the app removes location updates and registers a geofence. Leaving it wakes the service again.
- **No timers.** Uploads are triggered by new locations only, so there are no extra wake-ups.
- **Live only when watched.** The server tells the phone (`liveRequested`) whether anyone has the map open. If nobody is looking, points are batched and sent every 30 s. If somebody is, they are sent immediately over HTTPS.
- **Viewers connect only while the screen is visible.** The WebSocket is opened in `onStart` and closed in `onStop`.
- **Noise filtering.** Fixes worse than 60 m accuracy are dropped, speeds below 1 m/s count as standing still, and mode changes use hysteresis to avoid flip-flopping.
- **Tiny payloads.** Compact JSON batches, one shared HTTP client, keep-alive pings only on the live connection.

## Architecture

```
Android app (Kotlin, Compose)         Your server (Docker Compose)
┌───────────────────────────┐         ┌──────────────────────────────────┐
│ TrackingService           │  HTTPS  │ Reverse proxy / tunnel (TLS)     │
│  FusedLocationProvider    ├────────►│   └─► Ktor API                   │
│  + geofence idle mode     │ batches │         ├─ REST: circles, upload │
│ shared/ (KMP)             │         │         ├─ WebSocket: live feed  │
│  TrackingPolicy, client,  │◄────────┤         └─ JWT auth              │
│  buffer, uploader         │   WS    │ PostgreSQL (history + last pos.) │
│ MapLibre + OpenFreeMap    │  (live) └──────────────────────────────────┘
└───────────────────────────┘
```

### Repository layout

| Module | Description |
|---|---|
| `protocol/` | Data models (Kotlin Multiplatform) shared by the app and the server |
| `shared/` | Client logic in KMP: Ktor HTTP/WebSocket client, `TrackingPolicy`, point buffer, uploader |
| `androidApp/` | Android app: Jetpack Compose UI, MapLibre map, foreground location service, geofence receiver |
| `server/` | Ktor server with Exposed + PostgreSQL, WebSocket live feed, JWT auth |
| `docker-compose.yml` | Production setup: PostgreSQL and API |

### Tech stack

Kotlin 2.0 · Ktor 3 (server and client) · kotlinx.serialization · Exposed · PostgreSQL 16 · Jetpack Compose (Material 3) · Google Play Services Location (Fused provider and Geofencing) · MapLibre Native · OpenFreeMap tiles

## Getting started

### 1. Run the server

You need a Linux host with Docker and a public HTTPS address for the API, provided by your own reverse proxy or a tunnel (for example Cloudflare Tunnel).

```bash
git clone https://github.com/T4IK0N/namiar.git
cd namiar
```

Edit `.env`:

| Variable | Description |
|---|---|
| `POSTGRES_PASSWORD` | Database password |
| `JWT_SECRET` | At least 32 characters, generate with `openssl rand -hex 32` |
| `RETENTION_DAYS` | How long location history is kept (default and maximum `7`) |

Start everything:

```bash
docker compose up -d --build
curl https://namiar.example.com/health   # -> ok
```

The stack does not handle HTTPS itself. Point your reverse proxy or tunnel at the API (`api:8080` on the Docker network). WebSocket upgrades must be allowed. With Cloudflare Tunnel you do not need to open ports 80 or 443.

Memory limits in the compose file keep the whole stack small (about 320 MB for the API, 256 MB for PostgreSQL).

### 2. Build the Android app

1. Open the project in **Android Studio** (Ladybug or newer, JDK 17).
2. Run the `androidApp` configuration on a device with Google Play Services (Android 8.0+).
3. On first launch enter your server URL (`https://…`) and your name.
4. One person creates a circle, everybody else joins with the invite code.
5. Turn on **Share my location** and grant the location permissions. Choose *Allow all the time* when asked, otherwise the app cannot use the geofence idle mode and keeps sampling the GPS (every 60 s) instead of switching it off.

### Building only the server (no Android SDK)

```bash
NAMIAR_SERVER_ONLY=1 ./gradlew :server:installDist
```

The Docker image does exactly this.

## API overview

All endpoints except `/health` and `/v1/register` require `Authorization: Bearer <token>`.

| Method | Path | Description |
|---|---|---|
| `GET` | `/health` | Health check |
| `POST` | `/v1/register` | Create an anonymous account, returns `userId` and JWT |
| `GET` | `/v1/circles` | Circles of the current user |
| `POST` | `/v1/circles` | Create a circle |
| `POST` | `/v1/circles/join` | Join a circle with an invite code |
| `GET` | `/v1/circles/{id}/members` | Members with their last known location |
| `POST` | `/v1/locations` | Upload a batch of points, returns `liveRequested` |
| `WS` | `/v1/live` | Live stream of location updates for people sharing a circle with you |

## Privacy and security

- Everything stays on your server. There are no analytics, ads or third-party SDKs besides Google Play Services (used for location) and the map tile server.
- Accounts are anonymous: a display name and a random ID, no email or phone number.
- Location history is deleted after `RETENTION_DAYS`. Only members of a circle can see each other.
- Traffic is encrypted with TLS (provided by your reverse proxy or tunnel). If it terminates TLS at a third party (Cloudflare Tunnel does), that provider can technically read the traffic. Locations are **not** end-to-end encrypted, so the server operator can read them.
- Registration is open by default. If your server is public, put it behind a VPN, add a registration key or rate limiting.

## Known limitations

- The point buffer lives in memory. If the process is killed while offline, unsent points are lost (SQLDelight storage is planned).
- Tracking is not restarted automatically after a reboot (Android 14 forbids starting location foreground services from boot). Open the app and re-enable sharing.
- Requires Google Play Services. Phones without it (for example GrapheneOS) are not supported yet.
- There is no iOS app yet, only the shared modules are prepared for it.

## Roadmap

- [ ] iOS app (`CLLocationManager` with the shared `TrackingPolicy`)
- [ ] Persistent offline buffer (SQLDelight)
- [ ] Places and arrival / departure notifications
- [ ] Route history view
- [ ] End-to-end encryption with a per-circle key
- [ ] Registration key and rate limiting on the server
- [ ] Support for devices without Google Play Services (LocationManager, UnifiedPush)