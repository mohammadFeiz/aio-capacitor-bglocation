package com.aio.plugins.bglocation;

import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class LocationService extends Service {

    static final String EXTRA_URL = "url";
    static final String EXTRA_TOKEN = "token";

    private static final String TAG = "BGLocation";
    private static final int NOTIFICATION_ID = 1;
    private static final String CHANNEL_ID = "tracker";
    private static final long UPDATE_INTERVAL = 5000; // ms between fixes asked from each provider
    private static final long MIN_INTERVAL = 8000; // ms: send at most this often...
    private static final float MIN_DISTANCE = 20f; // ...unless moved this many meters
    private static final int HTTP_TIMEOUT = 15000; // ms, so one stuck request cannot block all later sends
    private static final String PREFS_NAME = "aio_bglocation";
    private static final String PREF_ACTIVE = "active";
    private static final String PREF_HEARTBEAT = "heartbeat";
    private static final String PREF_URL = "url";
    private static final String PREF_TOKEN = "token";
    private static final long HEARTBEAT_INTERVAL = 15000;
    private static final long HEARTBEAT_TTL = 45000;

    static boolean isRunning = false;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler heartbeatHandler = new Handler(Looper.getMainLooper());
    private LocationManager locationManager;
    private volatile String serverUrl;
    private volatile String token;
    private long lastSentTime = 0;
    private Location lastLocation;

    private final Runnable heartbeatRunnable = new Runnable() {
        @Override
        public void run() {
            writeServiceState(true);
            heartbeatHandler.postDelayed(this, HEARTBEAT_INTERVAL);
        }
    };

    private final LocationListener listener = new LocationListener() {
        @Override
        public void onLocationChanged(@NonNull Location location) {
            long now = System.currentTimeMillis();
            float distance = lastLocation != null ? location.distanceTo(lastLocation) : Float.MAX_VALUE;
            if (now - lastSentTime < MIN_INTERVAL && distance < MIN_DISTANCE) {
                return;
            }
            lastLocation = location;
            lastSentTime = now;
            double lat = location.getLatitude();
            double lng = location.getLongitude();
            executor.execute(() -> sendToServer(lat, lng, now));
        }

        // Before Android 11 these are abstract in LocationListener: without them the
        // framework throws AbstractMethodError when a provider is turned on or off.
        @Override
        public void onStatusChanged(String provider, int status, Bundle extras) {}

        @Override
        public void onProviderEnabled(@NonNull String provider) {}

        @Override
        public void onProviderDisabled(@NonNull String provider) {}
    };

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        if (intent != null && intent.hasExtra(EXTRA_URL)) {
            serverUrl = intent.getStringExtra(EXTRA_URL);
            token = intent.getStringExtra(EXTRA_TOKEN);
            // Kept so a restart by the system (null intent) still knows where to send.
            prefs.edit().putString(PREF_URL, serverUrl).putString(PREF_TOKEN, token).apply();
        } else {
            serverUrl = prefs.getString(PREF_URL, null);
            token = prefs.getString(PREF_TOKEN, null);
        }

        // Permission may have been revoked since the tracker was started (the system
        // restarts this service by itself): starting a location service then throws.
        if (!BGLocationPlugin.hasLocationPermission(this)) {
            Log.w(TAG, "Location permission is not granted: stopping the tracker");
            stopTracking();
            return START_NOT_STICKY;
        }

        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, createNotification(),
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ? ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION : 0);
        } catch (Exception error) {
            Log.e(TAG, "Could not start the foreground service", error);
            stopTracking();
            return START_NOT_STICKY;
        }

        isRunning = true;
        startHeartbeat();

        locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (locationManager != null) {
            locationManager.removeUpdates(listener);
            requestUpdates(LocationManager.GPS_PROVIDER);
            requestUpdates(LocationManager.NETWORK_PROVIDER);
        }

        return START_REDELIVER_INTENT;
    }

    private void stopTracking() {
        isRunning = false;
        writeServiceState(false);
        stopSelf();
    }

    /**
     * Subscribes even when the provider is turned off now: updates then start as soon as
     * the user turns it on. Only providers this device does not have at all are skipped.
     */
    private void requestUpdates(String provider) {
        List<String> providers = locationManager.getAllProviders();
        if (!providers.contains(provider)) {
            return;
        }
        try {
            locationManager.requestLocationUpdates(provider, UPDATE_INTERVAL, 0, listener, Looper.getMainLooper());
        } catch (SecurityException | IllegalArgumentException error) {
            Log.w(TAG, "Could not request updates from " + provider, error);
        }
    }

    public static boolean isActive(Context context) {
        if (isRunning || isServiceRunning(context)) {
            return true;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        boolean active = prefs.getBoolean(PREF_ACTIVE, false);
        long heartbeat = prefs.getLong(PREF_HEARTBEAT, 0);
        return active && System.currentTimeMillis() - heartbeat < HEARTBEAT_TTL;
    }

    private static boolean isServiceRunning(Context context) {
        ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (manager == null) {
            return false;
        }
        // Deprecated, but still lists the calling app's own services.
        for (ActivityManager.RunningServiceInfo service : manager.getRunningServices(Integer.MAX_VALUE)) {
            if (LocationService.class.getName().equals(service.service.getClassName())) {
                return true;
            }
        }
        return false;
    }

    private void startHeartbeat() {
        heartbeatHandler.removeCallbacks(heartbeatRunnable);
        writeServiceState(true);
        heartbeatHandler.postDelayed(heartbeatRunnable, HEARTBEAT_INTERVAL);
    }

    private void stopHeartbeat() {
        heartbeatHandler.removeCallbacks(heartbeatRunnable);
        writeServiceState(false);
    }

    private void writeServiceState(boolean active) {
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(PREF_ACTIVE, active)
                .putLong(PREF_HEARTBEAT, System.currentTimeMillis())
                .apply();
    }

    private Notification createNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager != null) {
                manager.createNotificationChannel(
                        new NotificationChannel(CHANNEL_ID, "Tracker", NotificationManager.IMPORTANCE_LOW));
            }
        }
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("Tracking active")
                .setContentText("Service running")
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setOngoing(true);
        // Tapping the notification opens the app.
        Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
        if (launch != null) {
            builder.setContentIntent(PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_IMMUTABLE));
        }
        return builder.build();
    }

    private void sendToServer(double lat, double lng, long timestamp) {
        String target = serverUrl;
        if (target == null || target.isEmpty()) {
            BGLocationPlugin.emitLocation(lat, lng, timestamp, false, "No server url");
            return;
        }
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(target).openConnection();
            conn.setConnectTimeout(HTTP_TIMEOUT);
            conn.setReadTimeout(HTTP_TIMEOUT);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            String bearer = token;
            if (bearer != null && !bearer.isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + bearer);
            }
            conn.setDoOutput(true);

            String json = "{\"lat\":" + lat + ",\"lng\":" + lng + ",\"timestamp\":" + timestamp + "}";
            try (OutputStream os = conn.getOutputStream()) {
                os.write(json.getBytes(StandardCharsets.UTF_8));
            }

            int responseCode = conn.getResponseCode();
            if (responseCode >= 200 && responseCode < 300) {
                BGLocationPlugin.emitLocation(lat, lng, timestamp, true, null);
            } else {
                BGLocationPlugin.emitLocation(lat, lng, timestamp, false, "HTTP " + responseCode);
            }
        } catch (Exception error) {
            String message = error.getMessage();
            BGLocationPlugin.emitLocation(lat, lng, timestamp, false,
                    message != null ? message : error.getClass().getSimpleName());
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    @Override
    public void onDestroy() {
        isRunning = false;
        stopHeartbeat();
        if (locationManager != null) {
            locationManager.removeUpdates(listener);
        }
        executor.shutdownNow();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
