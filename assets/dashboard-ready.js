// HA stays loaded. Reveal only the requested tab, after its render is ready.
(() => {
  const request = window.ksDashboardPopup;
  if (!request || !request.token) return;
  clearTimeout(window.ksDashboardReadyTimer);
  const token = request.token;
  const started = Date.now();
  let matchingSince = 0;
  let lastNavigation = 0;
  function descendants(root, result = []) {
    for (const element of root.querySelectorAll('*')) {
      result.push(element);
      if (element.shadowRoot) descendants(element.shadowRoot, result);
    }
    return result;
  }
  function check() {
    if (window.ksDashboardPopup?.token !== token) return;
    // HA may finish its initial router setup after onPageFinished; reapply the
    // requested tab in that case, without loading another HA document.
    if (document.querySelector('home-assistant')?.hass?.entities && location.pathname.replace(/^\//, '') !== request.path && Date.now() - lastNavigation > 1000) {
      lastNavigation = Date.now();
      history.replaceState(history.state, '', '/' + request.path + '?kiosk');
      window.dispatchEvent(new CustomEvent('location-changed', {detail:{replace:true}}));
    }
    const elements = descendants(document);
    const viewPath = request.path.split('/').pop();
    const view = elements.find(el => el.localName === 'hui-view'
      && (el._config?.path ?? String(el.index)) === viewPath && el.getBoundingClientRect().width > 0);
    const correct = location.pathname.replace(/^\//, '') === request.path && !!view;
    if (correct) KSPresentation.apply(view, KSOverlaySettings.presentation(view._config?.ks_overlay, request.device, request.presentation));
    const imagesReady = correct && descendants(view).filter(el => el.localName === 'img')
      .every(img => img.complete);
    window.ksDashboardDiagnostic = {path:location.pathname, expected:request.path,
      views:elements.filter(el=>el.localName==='hui-view').map(el=>({path:el._config?.path,index:el.index,width:el.getBoundingClientRect().width})),
      correct,imagesReady,cardAck:window.ksDashboardReadyToken===token,
      ha:!!document.querySelector('home-assistant'),
      haConnected:!!document.querySelector('home-assistant')?.hass?.connection?.connected,
      haData:!!document.querySelector('home-assistant')?.hass?.states,
      readyState:document.readyState};
    const viewElements = view ? descendants(view) : [];
    const errors = viewElements.filter(el => el.localName === 'hui-error-card');
    const cameraCards = viewElements.filter(el => el.localName === 'home-camera-card');
    function cameraCount(config) {
      if (!config || typeof config !== 'object') return 0;
      if (Array.isArray(config)) return config.reduce((n, value) => n + cameraCount(value), 0);
      return (config.type === 'custom:home-camera-card' ? 1 : 0)
        + Object.values(config).reduce((n, value) => n + cameraCount(value), 0);
    }
    const camerasReady = cameraCards.length >= cameraCount(view?._config) && cameraCards.every(card => {
      try {
        const video = card.frame?.contentDocument?.querySelector('video');
        return !!video && video.readyState >= 2 && video.videoWidth > 0
          && (video.getVideoPlaybackQuality?.().totalVideoFrames > 0 || video.currentTime > 0);
      } catch (_) { return false; }
    });
    window.ksDashboardDiagnostic.configurationErrors = errors.length;
    window.ksDashboardDiagnostic.camerasReady = camerasReady;
    const cardReady = !errors.length && camerasReady
      && (!request.wait_ready || window.ksDashboardReadyToken === token);
    if (correct && imagesReady && cardReady) {
      if (!matchingSince) matchingSince = Date.now();
      if (Date.now() - matchingSince >= 250) {
        requestAnimationFrame(() => requestAnimationFrame(() => {
          if (window.ksDashboardPopup?.token === token) KSDashboard.ready(String(token), JSON.stringify(KSOverlaySettings.resolve(view._config?.ks_overlay, request.device)));
        }));
        return;
      }
    } else matchingSince = 0;
    if (Date.now() - started > 20000) {
      KSDashboard.failed(String(token), JSON.stringify(window.ksDashboardDiagnostic));
      return;
    }
    window.ksDashboardReadyTimer = setTimeout(check, 100);
  }
  check();
})();
