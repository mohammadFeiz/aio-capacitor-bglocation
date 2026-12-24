import { registerPlugin } from '@capacitor/core';

import type { BGLocationPlugin } from './definitions';

const BGLocation = registerPlugin<BGLocationPlugin>('BGLocation', {
  web: () => import('./web').then((m) => new m.BGLocationWeb()),
});

export * from './definitions';
export { BGLocation };
