// SPDX-License-Identifier: Apache-2.0
// Presentation is scoped to a WebView and its current view, never an HA helper.
(() => {
  if (window.KSPresentation) return;
  let currentView, currentMode, timer;
  const hidden = new Map();
  const roots = new Map();
  const listeners = new WeakSet();
  const sheet = '[data-ks-control][data-ks-passive="true"]{display:none!important}';
  function elements(root, out = []) {
    for (const el of root.querySelectorAll('*')) {
      out.push(el);
      if (el.shadowRoot) elements(el.shadowRoot, out);
    }
    return out;
  }
  function restore() {
    for (const [el, old] of hidden) {
      if (old.value) el.style.setProperty('display', old.value, old.priority);
      else el.style.removeProperty('display');
      el.removeAttribute('data-ks-passive');
    }
    hidden.clear();
    for (const [root, entry] of roots) { entry.observer.disconnect(); entry.style.remove(); }
    roots.clear();
  }
  function rootStyle(root) {
    if (roots.has(root)) return;
    const style = document.createElement('style');
    style.textContent = sheet;
    root.appendChild(style);
    const observer = new MutationObserver(() => {
      clearTimeout(timer); timer = setTimeout(sweep, 0);
    });
    observer.observe(root, {childList:true,subtree:true});
    roots.set(root, {style,observer});
  }
  function hide(el) {
    if (!hidden.has(el)) hidden.set(el, {
      value:el.style.getPropertyValue('display'), priority:el.style.getPropertyPriority('display')
    });
    el.setAttribute('data-ks-passive', 'true');
    el.style.setProperty('display','none','important');
  }
  function send(frame, mode) {
    try {
      const url = new URL(frame.src, location.href);
      if (!['http:','https:'].includes(url.protocol)) return;
      frame.contentWindow?.postMessage({type:'ks-presentation',version:1,presentation:mode},url.origin);
    } catch (_) {}
  }
  function sweep() {
    if (!currentView?.isConnected) return;
    for (const [root, entry] of roots) {
      if (!(root.host || root).isConnected) { entry.observer.disconnect(); entry.style.remove(); roots.delete(root); }
    }
    for (const el of hidden.keys()) if (!el.isConnected) hidden.delete(el);
    const passive = currentMode === 'display-only';
    rootStyle(currentView);
    for (const el of elements(currentView)) {
      if (el.shadowRoot) rootStyle(el.shadowRoot);
      const config = el._config || el.config;
      // Only explicitly marked controls are hidden. Status icons/images survive.
      if (passive && (el.hasAttribute('data-ks-control') || config?.ks_control === true)) {
        const wrapper = el.closest('hui-card');
        hide(wrapper || el);
      }
      if (el.localName === 'iframe' && el.hasAttribute('data-ks-presentation-frame')) {
        send(el, currentMode);
        if (!listeners.has(el)) {
          el.addEventListener('load', () => send(el, currentMode || 'interactive'));
          listeners.add(el);
        }
      }
    }
  }
  function apply(view, mode) {
    mode = mode === 'display-only' ? mode : 'interactive';
    if (view !== currentView || mode !== currentMode) {
      restore(); currentView = view; currentMode = mode;
      window.ksDashboardPresentation = {version:1,presentation:mode};
      window.dispatchEvent(new CustomEvent('ks-presentation', {detail:window.ksDashboardPresentation}));
    }
    sweep();
  }
  window.KSPresentation = {apply};
})();
