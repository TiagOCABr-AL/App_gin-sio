// Service worker: permite instalar a aplicação e abri-la mesmo com a rede lenta.
// Os dados (/api/) vão sempre ao servidor; o resto usa a rede e, se falhar, a cópia guardada.
const CACHE = 'treinos-v19';
const FICHEIROS = ['/', '/index.html', '/estilo.css', '/app.js', '/biblioteca.js', '/cores.js', '/manifest.webmanifest', '/icone.svg', '/icone-192.png', '/icone-512.png',
  '/fonts/archivo.woff2', '/fonts/chakra-petch-600.woff2', '/fonts/chakra-petch-700.woff2', '/fonts/ibm-plex-sans-400.woff2', '/fonts/ibm-plex-sans-500.woff2', '/fonts/ibm-plex-sans-600.woff2', '/fonts/ibm-plex-mono-400.woff2', '/fonts/ibm-plex-mono-500.woff2'];
self.addEventListener('install', ev => { ev.waitUntil(caches.open(CACHE).then(c => c.addAll(FICHEIROS)).catch(() => {}).then(() => self.skipWaiting())); });
self.addEventListener('activate', ev => { ev.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => k !== CACHE).map(k => caches.delete(k)))).then(() => self.clients.claim())); });
self.addEventListener('fetch', ev => {
  const url = new URL(ev.request.url);
  if (ev.request.method !== 'GET' || url.origin !== location.origin || url.pathname.startsWith('/api/')) return;
  ev.respondWith(fetch(ev.request).then(r => {
    if (r.ok && r.type === 'basic' && !r.redirected) { const c = r.clone(); caches.open(CACHE).then(k => k.put(ev.request, c)); }
    return r;
  }).catch(() => caches.match(ev.request).then(r => r || caches.match('/'))));
});
// Botões da notificação do descanso: passam a ação à aplicação aberta; tocar na notificação abre o treino.
self.addEventListener('notificationclick', ev => {
  ev.notification.close();
  ev.waitUntil(self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then(cs => {
    if (ev.action === 'mais15' || ev.action === 'saltar') { cs.forEach(c => c.postMessage({ descanso: ev.action })); return; }
    const c = cs[0];
    if (c) { c.postMessage({ ir: '#treino' }); return c.focus().catch(() => {}); }
    return self.clients.openWindow('/#treino');
  }));
});
