import Foundation
import Capacitor

/**
 * Background tracking is implemented on Android only. On iOS the plugin answers like
 * the web implementation: no permission, never active, startTracker is unavailable.
 */
@objc(BGLocationPlugin)
public class BGLocationPlugin: CAPPlugin, CAPBridgedPlugin {
    public let identifier = "BGLocationPlugin"
    public let jsName = "BGLocation"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "getLocationPermission", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "getNotificationPermission", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "startTracker", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "stopTracker", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "isServiceActive", returnType: CAPPluginReturnPromise)
    ]

    @objc func getLocationPermission(_ call: CAPPluginCall) {
        call.resolve(["granted": false, "location": false, "background": false])
    }

    @objc func getNotificationPermission(_ call: CAPPluginCall) {
        call.resolve(["granted": false])
    }

    @objc func startTracker(_ call: CAPPluginCall) {
        call.unavailable("Background location tracking is not available on iOS.")
    }

    @objc func stopTracker(_ call: CAPPluginCall) {
        call.resolve()
    }

    @objc func isServiceActive(_ call: CAPPluginCall) {
        call.resolve(["active": false])
    }
}
