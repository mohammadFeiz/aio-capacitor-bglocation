# aio-capacitor-bglocation

Capacitor plugin that tracks the device location in a foreground service, keeps working
while the app is in the background, and posts every location to your server.

Android only. On iOS and the web the plugin reports no permission and `startTracker` rejects.

## Install

```bash
npm install aio-capacitor-bglocation
npx cap sync
```

## Usage

```ts
import { BGLocation } from 'aio-capacitor-bglocation';

const { granted } = await BGLocation.getLocationPermission();
await BGLocation.getNotificationPermission();

const handle = await BGLocation.addListener('tracker', (data) => {
  console.log(data.lat, data.lng, data.sendSuccess, data.sendError);
});

await BGLocation.startTracker({ url: 'https://example.com/locations', token: 'my-token' });
// ...
await BGLocation.stopTracker();
await handle.remove();
```

## What is sent

Each location is posted to `url` as JSON:

```json
{ "lat": 35.7, "lng": 51.4, "timestamp": 1766400000000 }
```

with `Content-Type: application/json` and, when `token` is not empty,
`Authorization: Bearer <token>`. A location is sent at most every 8 seconds, unless the
device moved 20 meters or more. Requests time out after 15 seconds.

## API

| Method | Returns | Description |
|---|---|---|
| `getLocationPermission({ background? })` | `{ granted, location, background }` | Asks for location (precise or approximate) and, on Android 10+, background location. On Android 11+ background location opens the app's settings page. With `background: false` (default `true`) background location is only reported, not asked for: explain why first, then call again with `background: true`. `location` is all `startTracker` needs; `background` lets the service keep working after Android restarts it; `granted` is both. |
| `getNotificationPermission()` | `{ granted: boolean }` | Asks for notification permission (Android 13+), needed to show the tracking notification. |
| `startTracker({ url, token })` | `void` | Starts the foreground service. Rejects with `code` `INVALID_URL` (not an http(s) address), `PERMISSION_DENIED` (no location permission), or without a code when Android refuses to start the service (for example while the app is in the background). |
| `stopTracker()` | `void` | Stops the service. |
| `isServiceActive()` | `{ active: boolean }` | Whether the service is running. |
| `addListener('tracker', fn)` | `PluginListenerHandle` | `fn` receives a `LocationData` after each send attempt. Points sent while no listener is attached are kept and delivered all at once to the next listener. |
| `removeAllListeners()` | `void` | Removes all listeners. |

```ts
interface LocationData {
  lat: number;
  lng: number;
  timestamp: number; // ms since epoch, the timestamp posted to the server
  sendSuccess: boolean;
  sendError: string | null; // e.g. "HTTP 500" or a network error; null on success
}
```

## Android notes

- The service restarts by itself if Android kills it, and keeps the last `url` and `token`.
- If location permission is revoked, the service stops instead of crashing.
- Turning GPS on after the tracker started is picked up without restarting it.
