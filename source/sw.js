'use strict';
const CACHE_NAME = 'tinytoes-shell-v7';
const SHELL_URLS = ['/', '/index.html', '/tinytoes-api.js', '/manifest.webmanifest', '/tinytoes-icon.svg', '/tinytoes-official-logo.jpg'];

self.addEventListener('install', event => {
  event.waitUntil((async () => {
    const cache = await caches.open(CACHE_NAME);
    // Cache each shell resource independently: one optional/missing alias must not
    // abort the whole install and leave the app without an offline service worker.
    await Promise.all(SHELL_URLS.map(async path => {
      try {
        const response = await fetch(path, { cache: 'reload' });
        if (response && response.ok) await cache.put(path, response);
      } catch (error) { /* A later online visit can fill this cache entry. */ }
    }));
    await self.skipWaiting();
  })());
});

self.addEventListener('activate', event => {
  event.waitUntil((async () => {
    const names = await caches.keys();
    await Promise.all(names.filter(name => name.startsWith('tinytoes-shell-') && name !== CACHE_NAME).map(name => caches.delete(name)));
    await self.clients.claim();
  })());
});

self.addEventListener('fetch', event => {
  const request = event.request;
  const url = new URL(request.url);
  if (request.method !== 'GET' || url.origin !== self.location.origin) return;
  if (url.pathname.startsWith('/api/')) return;

  if (request.mode === 'navigate') {
    event.respondWith((async () => {
      try {
        const response = await fetch(request);
        if (response && response.ok) {
          const cache = await caches.open(CACHE_NAME);
          await cache.put(request, response.clone());
          await cache.put('/index.html', response.clone());
          await cache.put('/', response.clone());
        }
        return response;
      } catch {
        return (await caches.match(request)) || (await caches.match('/index.html')) || (await caches.match('/')) || Response.error();
      }
    })());
    return;
  }

  event.respondWith((async () => {
    const cached = await caches.match(request);
    try {
      const response = await fetch(request);
      if (response && response.ok) {
        const cache = await caches.open(CACHE_NAME);
        cache.put(request, response.clone()).catch(() => {});
      }
      return response;
    } catch {
      return cached || Response.error();
    }
  })());
});

// Firebase Cloud Messaging sends data-only messages; this worker displays them once.
self.addEventListener('push', event => {
  event.waitUntil((async () => {
    let payload = {};
    try { payload = event.data ? event.data.json() : {}; } catch (error) {}
    const data = payload.data || {};
    const notification = payload.notification || {};
    const title = notification.title || data.title || 'Tiny Toes';
    const body = notification.body || data.body || 'You have a new school update.';
    await self.registration.showNotification(title, {
      body,
      icon: './tinytoes-icon.svg',
      badge: './tinytoes-icon.svg',
      tag: data.eventId || data.tag || 'tinytoes-update',
      data: { url: data.url || './', route: data.route || '' },
      renotify: false
    });
  })());
});

self.addEventListener('notificationclick', event => {
  event.notification.close();
  const target = event.notification.data || {};
  const safeUrl = new URL(target.url || './', self.location.origin);
  if (safeUrl.origin !== self.location.origin) safeUrl.href = self.location.origin + '/';
  event.waitUntil((async () => {
    const windows = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
    for (const client of windows) {
      if ('focus' in client) {
        await client.focus();
        if (target.route && 'postMessage' in client) client.postMessage({ type: 'TINYTOES_NOTIFICATION_OPEN', route: target.route });
        return;
      }
    }
    await self.clients.openWindow(safeUrl.href);
  })());
});
