// Service worker: permite instalar a aplicação e abri-la mesmo com a rede lenta.
// Os dados (/api/) vão sempre ao servidor; o resto usa a rede e, se falhar, a cópia guardada.
const CACHE = 'treinos-v4';
const FICHEIROS = ['/', '/index.html', '/estilo.css', '/app.js', '/biblioteca.js', '/manifest.webmanifest', '/icone.svg', '/icone-192.png', '/icone-512.png',
  '/fonts/archivo.woff2', '/fonts/jetbrains-mono-400.woff2', '/fonts/jetbrains-mono-500.woff2'];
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
