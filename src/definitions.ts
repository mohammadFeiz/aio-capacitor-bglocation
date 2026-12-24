import type { PluginListenerHandle } from '@capacitor/core';

/** One location fix, sent to the server, as reported to the 'tracker' listener. */
export interface LocationData {
    lat: number;
    lng: number;
    /** When the fix was taken for sending (ms since epoch): the timestamp posted to the server. */
    timestamp: number;
    sendSuccess: boolean;
    /** Why sending failed (e.g. "HTTP 500" or a network error), null when it succeeded. */
    sendError: string | null;
}

export interface LocationPermissionResult {
    /** location and background are both granted. */
    granted: boolean;
    /** Precise or approximate location: all startTracker needs. */
    location: boolean;
    /** "Allow all the time" (Android 10+): lets the service keep working after Android restarts it. */
    background: boolean;
}

/** Error codes startTracker rejects with (error.code). */
export type BGLocationErrorCode = 'INVALID_URL' | 'PERMISSION_DENIED';

export interface BGLocationPlugin {
    /**
     * Asks for location permission (precise or approximate) and, on Android 10+,
     * for background location (Android 11+ opens the settings page for it).
     * With background: false (default true) background location is not asked for, only
     * reported: show your explanation first, then call again with background: true.
     */
    getLocationPermission(options?: { background?: boolean }): Promise<LocationPermissionResult>;
    /** Asks for notification permission (Android 13+), needed to show the tracking notification. */
    getNotificationPermission(): Promise<{ granted: boolean }>;
    /**
     * Starts the foreground service that posts each location to url as JSON
     * {lat, lng, timestamp}, with "Authorization: Bearer <token>" when token is not empty.
     * Rejects with code INVALID_URL when url is not an http(s) address, PERMISSION_DENIED
     * when location permission is missing, or without a code when the service cannot start.
     */
    startTracker(options: { url: string; token: string }): Promise<void>;
    stopTracker(): Promise<void>;
    isServiceActive(): Promise<{ active: boolean }>;
    /**
     * Points that arrive while no listener is attached are kept, and delivered all at once
     * to the first listener added.
     */
    addListener(
        eventName: 'tracker',
        listenerFunc: (data: LocationData) => void,
    ): Promise<PluginListenerHandle>;
    removeAllListeners(): Promise<void>;
}
