import { WebPlugin } from '@capacitor/core';

import type { BGLocationPlugin, LocationPermissionResult } from './definitions';

/** Background tracking needs the native service: on the web nothing is tracked. */
export class BGLocationWeb extends WebPlugin implements BGLocationPlugin {
  async getLocationPermission(): Promise<LocationPermissionResult> {
    return { granted: false, location: false, background: false };
  }
  async getNotificationPermission(): Promise<{ granted: boolean }> {
    return { granted: false };
  }
  async startTracker(): Promise<void> {
    throw this.unavailable('Background location tracking is not available on the web.');
  }
  async stopTracker(): Promise<void> {
    return;
  }
  async isServiceActive(): Promise<{ active: boolean }> {
    return { active: false };
  }
}
