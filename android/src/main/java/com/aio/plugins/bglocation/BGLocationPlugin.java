package com.aio.plugins.bglocation;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;

import androidx.core.content.ContextCompat;

import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;

import org.json.JSONObject;

@CapacitorPlugin(name = "BGLocation", permissions = {
        @Permission(alias = "location", strings = {
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
        }),
        @Permission(alias = "backgroundLocation", strings = {
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
        }),
        @Permission(alias = "notifications", strings = {
                Manifest.permission.POST_NOTIFICATIONS
        })
})
public class BGLocationPlugin extends Plugin {
    private static BGLocationPlugin instance;

    @Override
    public void load() {
        instance = this;
    }

    @Override
    protected void handleOnDestroy() {
        // The service can outlive the app UI: do not keep a dead bridge around.
        if (instance == this) {
            instance = null;
        }
        super.handleOnDestroy();
    }

    /** Called by LocationService (from its worker thread) after each send attempt. */
    static void emitLocation(double lat, double lng, long timestamp, boolean sendSuccess, String sendError) {
        BGLocationPlugin plugin = instance;
        if (plugin == null || plugin.getBridge() == null) {
            return;
        }
        JSObject data = new JSObject();
        data.put("lat", lat);
        data.put("lng", lng);
        data.put("timestamp", timestamp);
        data.put("sendSuccess", sendSuccess);
        // JSONObject drops a key put with null: JSONObject.NULL keeps it as null in JS.
        data.put("sendError", sendError != null ? sendError : JSONObject.NULL);
        // Run on the plugin thread, where addListener runs too: Capacitor keeps the points
        // that arrive while no listener is attached in a list that is not thread safe.
        plugin.getBridge().execute(() -> plugin.notifyListeners("tracker", data, true));
    }

    /**
     * Precise or approximate location is enough: on Android 12+ the user may grant
     * only approximate location, and the "location" alias would then not count as granted.
     */
    static boolean hasLocationPermission(Context context) {
        return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean needsBackgroundLocationPermission() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && getPermissionState("backgroundLocation") != PermissionState.GRANTED;
    }

    @PluginMethod
    public void getLocationPermission(PluginCall call) {
        if (!hasLocationPermission(getContext())) {
            requestPermissionForAlias("location", call, "locationPermCallback");
            return;
        }
        if (shouldAskBackground(call)) {
            requestPermissionForAlias("backgroundLocation", call, "backgroundLocationPermCallback");
            return;
        }
        resolveLocationPermission(call);
    }

    /**
     * Option background (default true): also ask for background location. With false only
     * the current state of background location is reported, so the app can explain first.
     */
    private boolean shouldAskBackground(PluginCall call) {
        return Boolean.TRUE.equals(call.getBoolean("background", true)) && needsBackgroundLocationPermission();
    }

    @PermissionCallback
    private void locationPermCallback(PluginCall call) {
        // Background location can only be asked for once foreground location is granted.
        if (hasLocationPermission(getContext()) && shouldAskBackground(call)) {
            requestPermissionForAlias("backgroundLocation", call, "backgroundLocationPermCallback");
            return;
        }
        resolveLocationPermission(call);
    }

    @PermissionCallback
    private void backgroundLocationPermCallback(PluginCall call) {
        resolveLocationPermission(call);
    }

    private void resolveLocationPermission(PluginCall call) {
        boolean location = hasLocationPermission(getContext());
        boolean background = location && !needsBackgroundLocationPermission();
        JSObject ret = new JSObject();
        ret.put("granted", background);
        // startTracker needs only location; background helps the service survive restarts.
        ret.put("location", location);
        ret.put("background", background);
        call.resolve(ret);
    }

    @PluginMethod
    public void getNotificationPermission(PluginCall call) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || getPermissionState("notifications") == PermissionState.GRANTED) {
            resolveGranted(call, true);
            return;
        }
        requestPermissionForAlias("notifications", call, "notificationPermissionCallback");
    }

    @PermissionCallback
    private void notificationPermissionCallback(PluginCall call) {
        resolveGranted(call, getPermissionState("notifications") == PermissionState.GRANTED);
    }

    private void resolveGranted(PluginCall call, boolean granted) {
        JSObject ret = new JSObject();
        ret.put("granted", granted);
        call.resolve(ret);
    }

    @PluginMethod
    public void startTracker(PluginCall call) {
        String url = call.getString("url");
        String token = call.getString("token", "");
        if (!isHttpUrl(url)) {
            call.reject("url must be a valid http(s) address", "INVALID_URL");
            return;
        }
        Context context = getContext();
        // Android 14+ throws (and would crash the service) when a location foreground
        // service starts without location permission.
        if (!hasLocationPermission(context)) {
            call.reject("Location permission is not granted. Call getLocationPermission() first.", "PERMISSION_DENIED");
            return;
        }
        Intent intent = new Intent(context, LocationService.class);
        intent.putExtra(LocationService.EXTRA_URL, url.trim());
        intent.putExtra(LocationService.EXTRA_TOKEN, token);
        try {
            ContextCompat.startForegroundService(context, intent);
            call.resolve();
        } catch (Exception error) {
            // e.g. Android 12+ refuses to start a foreground service while the app is in the background.
            call.reject("Could not start the tracker: " + error.getMessage(), error);
        }
    }

    private static boolean isHttpUrl(String url) {
        if (url == null || url.trim().isEmpty()) {
            return false;
        }
        Uri uri = Uri.parse(url.trim());
        String scheme = uri.getScheme();
        String host = uri.getHost();
        return ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) && host != null && !host.isEmpty();
    }

    @PluginMethod
    public void stopTracker(PluginCall call) {
        try {
            getContext().stopService(new Intent(getContext(), LocationService.class));
            call.resolve();
        } catch (Exception error) {
            call.reject("Could not stop the tracker: " + error.getMessage(), error);
        }
    }

    @PluginMethod
    public void isServiceActive(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("active", LocationService.isActive(getContext()));
        call.resolve(ret);
    }
}
