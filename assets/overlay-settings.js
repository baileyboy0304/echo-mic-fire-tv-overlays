// SPDX-License-Identifier: Apache-2.0
// Shared validation contract for the HA editor and Android readiness bridge.
(() => {
  const positions = ['top-left','top','top-right','left','center','right','bottom-left','bottom','bottom-right'];
  function clean(input = {}) {
    const out = {};
    for (const [key, min, max] of [['width',20,100],['height',20,100],['duration',0,3600]]) {
      const value = input[key];
      if (typeof value === 'number' && Number.isFinite(value)) out[key] = Math.round(Math.max(min, Math.min(max, value)));
    }
    if (positions.includes(input.position)) out.position = input.position;
    if (['auto','interactive','display-only'].includes(input.presentation)) out.presentation = input.presentation;
    return out;
  }
  function resolve(config, device) {
    return {...clean(config?.defaults), ...clean(config?.devices?.[device])};
  }
  function presentation(config, device, fallback = 'interactive') {
    const mode = resolve(config, device).presentation;
    return mode && mode !== 'auto' ? mode : (fallback === 'display-only' ? fallback : 'interactive');
  }
  globalThis.KSOverlaySettings = {clean, resolve, positions, presentation};
})();
