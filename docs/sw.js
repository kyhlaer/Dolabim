const CACHE_PREFIX = 'dolabim-pwa-';
const CACHE_NAME = `${CACHE_PREFIX}v1.43.312`;
const APP_SHELL_URLS = [
  './',
  './index.html',
  './privacy.html',
  './delete-account.html',
  './child-safety.html',
  './manifest.webmanifest',
  './css/styles.css',
  './data/tr-places.txt',
  './js/security.js',
  './js/content-moderation.js',
  './js/media-moderation.js',
  './js/safety-guard.js',
  './js/safety-ui.js',
  './js/boot-guard.js',
  './js/icons.js',
  './js/constants.js',
  './js/lookbook-data.js',
  './js/curated-lookbook.js',
  './js/winter-theme.js',
  './js/storage.js',
  './js/backup.js',
  './js/price-extraction-engine.js',
  './js/price-tracker.js',
  './js/studio-processor.js',
  './js/recommendation-engine.js',
  './js/pwa-install.js',
  './js/cropper-modal.js',
  './js/bg-mask-editor.js',
  './js/tryon3d-modal.js',
  './js/analytics.js',
  './js/oauth-auth.js',
  './js/social.js',
  './js/gif-library.js',
  './js/social-feed.js',
  './js/photo-lightbox.js',
  './js/profile-ui.js',
  './js/feed-ui.js',
  './js/pin-ui.js',
  './js/dm-service.js',
  './js/borrow-service.js',
  './js/dm-ui.js',
  './js/app.js',
  './icons/icon-192.png?v=4',
  './icons/icon-512.png?v=4',
  './icons/splash-logo-thin.png?v=1',
  './icons/icon-maskable-192.png?v=4',
  './icons/icon-maskable-512.png?v=4',
  './icons/apple-touch-icon.png?v=4'
];

const LAZY_DECODER_URLS = [
  './js/vendor/libheif.js',
  './js/vendor/utif.js'
];

const ALLOWED_SHELL_PATHS = new Set(
  [...APP_SHELL_URLS, ...LAZY_DECODER_URLS].map((u) => new URL(u, self.location.href).pathname)
);

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches.open(CACHE_NAME).then((cache) => cache.addAll(
      APP_SHELL_URLS.map((url) => new Request(url, { cache: 'reload' }))
    ))
  );
  self.skipWaiting();
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys().then((keys) =>
      Promise.all(keys.filter((key) => key.startsWith(CACHE_PREFIX) && key !== CACHE_NAME)
        .map((key) => caches.delete(key)))
    ).then(() => self.clients.claim())
  );
});

self.addEventListener('fetch', (event) => {
  const req = event.request;
  if (req.method !== 'GET') return;

  let url;
  try {
    url = new URL(req.url);
  } catch {
    return;
  }

  if (url.origin !== self.location.origin || !ALLOWED_SHELL_PATHS.has(url.pathname)) {
    return;
  }

  // Network-first strictly for allowlisted local shell assets
  event.respondWith(
    fetch(req, { cache: 'no-cache' })
      .then((res) => {
        if (res && res.status === 200 && res.type === 'basic' && !res.redirected) {
          const clone = res.clone();
          caches.open(CACHE_NAME).then((c) => c.put(req, clone)).catch(() => {});
        }
        return res;
      })
      .catch(() => caches.match(req))
  );
});

// Page timers and periodic sync share one checkpoint, including across open tabs.
let inboxWork = Promise.resolve();
function queueInbox(event, sessionUpdate) {
  const run = inboxWork.then(() => checkInbox(sessionUpdate));
  inboxWork = run.catch(() => {});
  event.waitUntil(run);
}

self.addEventListener('message', event => {
  if (event.data?.type === 'inbox-session') queueInbox(event, event.data);
});
self.addEventListener('periodicsync', event => {
  if (event.tag === 'social-inbox') queueInbox(event);
});

async function openInboxStore() {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open('dolabim_inbox', 1);
    req.onupgradeneeded = () => req.result.createObjectStore('state');
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}
function inboxState(db, value) {
  return new Promise((resolve, reject) => {
    const tx = db.transaction('state', value === undefined ? 'readonly' : 'readwrite');
    const store = tx.objectStore('state');
    const req = value === undefined ? store.get('current') : store.put(value, 'current');
    tx.oncomplete = () => resolve(req.result);
    tx.onabort = () => reject(tx.error);
  });
}

async function checkInbox(update) {
  if (self.Notification?.permission !== 'granted') return;
  const db = await openInboxStore();
  try {
    let state = await inboxState(db);
    if (update) {
      const session = update.session;
      if (!session) { await inboxState(db, null); return; }
      if (state?.uid !== session.uid) state = { uid: session.uid, time: Date.now(), next: 0 };
      if (!state.auth || session.expiresAtMs >= state.auth.expiresAtMs) state.auth = session;
      state.muted = update.muted;
      await inboxState(db, state);
    }
    if (!state?.auth || Date.now() < state.next) return;
    const auth = state.auth;
    // Reserve the next attempt before doing I/O, even if the network goes away.
    state.next = Date.now() + 120000;
    await inboxState(db, state);
    if (!auth.idToken || !(Date.now() < Number(auth.expiresAtMs))) {
      const response = await fetch('https://securetoken.googleapis.com/v1/token?key=' + encodeURIComponent(auth.apiKey), {
        method: 'POST', body: new URLSearchParams({ grant_type: 'refresh_token', refresh_token: auth.refreshToken }),
        signal: AbortSignal.timeout(12000)
      });
      if (!response.ok) return;
      const token = await response.json();
      if (token.user_id !== state.uid || !token.id_token) return;
      Object.assign(auth, { idToken: token.id_token, refreshToken: token.refresh_token || auth.refreshToken,
        expiresAtMs: Date.now() + (Number(token.expires_in) - 90) * 1000 });
      await inboxState(db, state);
    }
    const fields = ['createdAtMs', 'type', 'fromUid', 'fromUsername', 'fromDisplayName', 'read', 'previewText'];
    const values = [{ integerValue: String(state.time) }];
    if (state.name) values.push({ referenceValue: state.name });
    const response = await fetch('https://firestore.googleapis.com/v1/projects/dolabim-stats/databases/(default)/documents/notifications/' +
      encodeURIComponent(state.uid) + ':runQuery', {
      method: 'POST', headers: { Authorization: 'Bearer ' + auth.idToken, 'Content-Type': 'application/json' },
      signal: AbortSignal.timeout(12000),
      body: JSON.stringify({ structuredQuery: {
        from: [{ collectionId: 'items' }], select: { fields: fields.map(fieldPath => ({ fieldPath })) },
        orderBy: ['createdAtMs', '__name__'].map(fieldPath => ({ field: { fieldPath }, direction: 'ASCENDING' })),
        startAt: { values, before: false }, limit: 32
      } })
    });
    if (response.status === 429) {
      state.next = Date.now() + 60 * 60000;
      await inboxState(db, state);
    }
    if (!response.ok) return;
    for (const { document: doc } of await response.json()) {
      if (!doc) continue;
      const f = doc.fields;
      const type = f.type?.stringValue || '';
      const dm = type.startsWith('dm_');
      const uid = f.fromUid?.stringValue;
      if (!f.read?.booleanValue && !(dm && state.muted?.includes(uid))) {
        const rawPreview = f.previewText?.stringValue || '';
        const docId = String(doc.name || '').split('/').pop() || '';
        const isCommentReply = type === 'post_comment' && rawPreview.startsWith('↩ ');
        const isCommentLike = type === 'comment_like'
          || /^cl_[0-9a-f]{24}$/.test(docId)
          || (!docId && type === 'post_like' && (rawPreview.startsWith('♥ ') || rawPreview.trim() === '♥'));
        const displayPreview = isCommentReply
          ? rawPreview.slice(2).trim()
          : (isCommentLike ? rawPreview.replace(/^♥\s*/, '').trim() : rawPreview);
        const titles = { dm_request: 'Yeni mesaj isteği', dm_message: 'Yeni mesaj', dm_post_reply: 'Gönderine özel yanıt',
          follow_request: 'Yeni takip isteği', follow_accepted: 'Takip isteği onaylandı', new_follower: 'Yeni takipçi',
          post_like: isCommentLike ? 'Yorumun beğenildi' : 'Yeni beğeni',
          comment_like: 'Yorumun beğenildi',
          post_comment: isCommentReply ? 'Yorumuna yanıt' : 'Yeni yorum',
          borrow_request: 'Yeni Ödünç İsteği',
          borrow_accepted: 'Ödünç İsteğin Onaylandı',
          borrow_declined: 'Ödünç İsteğin Reddedildi' };
        const actorLabel = f.fromUsername?.stringValue
          ? '@' + f.fromUsername.stringValue
          : (f.fromDisplayName?.stringValue || '');
        const quotedMatch = /^"([^"]{1,120})"/.exec(rawPreview.trim());
        const borrowItem = quotedMatch?.[1] || rawPreview.trim().slice(0, 80) || 'parça';
        let notifBody = [f.fromUsername?.stringValue || f.fromDisplayName?.stringValue, displayPreview].filter(Boolean).join(' · ');
        if (type === 'borrow_request') {
          notifBody = `${actorLabel || 'Bir arkadaşın'}, "${borrowItem}" parçasını ödünç almak istiyor. Onaylıyor musun?`;
        } else if (type === 'borrow_accepted') {
          notifBody = `${actorLabel || 'Bir arkadaşın'}, "${borrowItem}" için ödünç alma isteğini onayladı!`;
        } else if (type === 'borrow_declined') {
          notifBody = `${actorLabel || 'Bir arkadaşın'}, "${borrowItem}" için ödünç alma isteğini şu an için reddetti.`;
        }
        const opensDm = dm || type === 'borrow_accepted' || type === 'borrow_declined';
        await self.registration.showNotification(titles[type] || 'Dolabım', {
          body: notifBody,
          tag: doc.name, icon: new URL('./icons/icon-192.png', self.registration.scope).href,
          data: { inbox: (opensDm && uid) ? 'dm-' + uid : 'activity' }
        });
      }
      const ts = Number(f?.createdAtMs?.integerValue || f?.createdAtMs?.doubleValue || 0);
      if (ts > 0) {
        state.time = ts;
        state.name = doc.name;
      }
    }
    await inboxState(db, state);
  } finally {
    db.close();
  }
}

const SAFE_OPEN_ITEM_ID_RE = /^[a-zA-Z0-9._:-]{1,128}$/;

self.addEventListener('notificationclick', event => {
  event.notification.close();
  const data = event.notification.data || {};
  const wishItem = typeof data.wishlistItem === 'string' && SAFE_OPEN_ITEM_ID_RE.test(data.wishlistItem)
    ? data.wishlistItem
    : '';
  const url = new URL('./', self.registration.scope);
  if (wishItem) url.searchParams.set('wishlistItem', wishItem);
  else if (data.inbox) url.searchParams.set('inbox', data.inbox);
  event.waitUntil((async () => {
    const windows = await clients.matchAll({ type: 'window', includeUncontrolled: true });
    const tab = windows.find(client => client.url.startsWith(self.registration.scope));
    if (tab) {
      if (wishItem && typeof tab.postMessage === 'function') {
        const focusPromise = tab.focus().catch(() => null);
        const handled = await new Promise((resolve) => {
          let settled = false;
          const finish = (ok) => {
            if (settled) return;
            settled = true;
            clearTimeout(timer);
            resolve(ok);
          };
          const timer = setTimeout(() => finish(false), 600);
          try {
            const channel = new MessageChannel();
            channel.port1.onmessage = (e) => finish(Boolean(e.data?.ok));
            tab.postMessage({ type: 'dolabim-open-item', itemId: wishItem }, [channel.port2]);
          } catch {
            finish(false);
          }
        });
        if (handled) {
          await focusPromise;
          return;
        }
      }
      try {
        const navigated = await tab.navigate(url.href);
        if (navigated) return navigated.focus();
      } catch {}
    }
    return clients.openWindow(url.href);
  })());
});
