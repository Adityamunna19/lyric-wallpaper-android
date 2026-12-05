// Gives the web pages the same `window.bridge` the Mac app uses, backed by the Android app.
(function () {
  if (!window.AndroidBridge) return;
  const subs = {};
  const on = ch => cb => { (subs[ch] = subs[ch] || []).push(cb); };
  window.__emit = (ch, p) => { (subs[ch] || []).forEach(cb => { try { cb(p); } catch (e) {} }); };
  window.bridge = {
    platform: 'android',
    onTrack: on('np:track'), onTick: on('np:tick'), onCfg: on('cfg'), onStatus: on('status'), onState: on('state'),
    getState: () => Promise.resolve(JSON.parse(AndroidBridge.getState())),
    set: p => AndroidBridge.set(JSON.stringify(p)),
    ctl: c => AndroidBridge.ctl(c),
    openAccess: () => AndroidBridge.openAccess(),
    openWallpaper: () => AndroidBridge.openWallpaper(),
    openFullscreen: () => AndroidBridge.openFullscreen()
  };
})();
