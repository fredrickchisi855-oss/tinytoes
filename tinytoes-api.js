/* Tiny Toes API/offline foundation. No credentials or setup secrets are stored here. */
(() => {
  'use strict';
  const API_BASE = 'https://tinytoes-management-api-preview.tinytoes-preschool.workers.dev';
  const DB_NAME = 'tinytoes-offline-v1';
  const DB_VERSION = 4;
  const STORE = 'operations';
  const RECORD_STORE = 'server_records';
  const PRIVATE_STORE = 'private_cache';
  const roleToUi = { owner: 'Admin', administrator: 'Admin', teacher: 'Teacher', receptionist: 'Receptionist', parent: 'Parent', cashier: 'Cashier', accountant: 'Accountant' };
  let dbPromise;
  let flushInFlight = null;
  let lastConnectionCheck = null;

  function openDb() {
    if (!('indexedDB' in window)) return Promise.reject(new Error('This browser does not support durable offline storage.'));
    if (!dbPromise) {
      dbPromise = new Promise((resolve, reject) => {
        let settled = false;
        const finish = (callback, value) => {
          if (settled) return;
          settled = true;
          clearTimeout(openTimeout);
          callback(value);
        };
        const openTimeout = setTimeout(() => {
          dbPromise = null;
          finish(reject, new Error('Local school storage did not respond. The sign-in screen is available; saved records have not been deleted.'));
        }, 8000);
        let req;
        try {
          req = indexedDB.open(DB_NAME, DB_VERSION);
        } catch (error) {
          dbPromise = null;
          finish(reject, error);
          return;
        }
        req.onupgradeneeded = () => {
          const db = req.result;
          if (!db.objectStoreNames.contains(STORE)) {
            const store = db.createObjectStore(STORE, { keyPath: 'op_id' });
            store.createIndex('created_at', 'created_at');
          }
          if (!db.objectStoreNames.contains(RECORD_STORE)) {
            const records = db.createObjectStore(RECORD_STORE, { keyPath: 'key' });
            records.createIndex('branch_id', 'branch_id');
            records.createIndex('entity_type', 'entity_type');
          }
          if (!db.objectStoreNames.contains(PRIVATE_STORE)) db.createObjectStore(PRIVATE_STORE, { keyPath: 'key' });
        };
        req.onsuccess = () => {
          const db = req.result;
          db.onversionchange = () => { db.close(); dbPromise = null; };
          finish(resolve, db);
        };
        req.onerror = () => {
          const error = req.error || new Error('Could not open offline database.');
          dbPromise = null;
          finish(reject, error);
        };
        req.onblocked = () => {
          dbPromise = null;
          finish(reject, new Error('Offline storage is busy in another Tiny Toes tab. Close other Tiny Toes tabs and try again.'));
        };
      });
    }
    return dbPromise;
  }

  // IndexedDB can open successfully yet leave an individual transaction pending forever
  // on some mobile browsers. Bound each transaction so startup can use the safe local cache.
  function withLocalTimeout(promise, message, timeoutMs = 8000) {
    let timer;
    return Promise.race([
      Promise.resolve(promise),
      new Promise((_, reject) => {
        timer = setTimeout(() => reject(new Error(message)), timeoutMs);
      })
    ]).finally(() => { if (timer) clearTimeout(timer); });
  }

  async function connectionTest() {
    const started = performance.now();
    try {
      const response = await fetch(`${API_BASE}/health`, { method: 'GET', cache: 'no-store', credentials: 'omit' });
      if (!response.ok) throw new Error(`Health check failed (${response.status})`);
      const payload = await response.json();
      const latencyMs = Math.max(0, Math.round(performance.now() - started));
      lastConnectionCheck = { online: true, latencyMs, quality: latencyMs < 250 ? 'fast' : latencyMs < 800 ? 'moderate' : 'slow', database: payload.database || 'unknown', checkedAt: Date.now() };
      return lastConnectionCheck;
    } catch (error) {
      lastConnectionCheck = { online: false, latencyMs: null, quality: 'unreachable', error: error.message, checkedAt: Date.now() };
      return lastConnectionCheck;
    }
  }
  async function request(path, options = {}) {
    // A stalled mobile connection must never leave session restoration waiting forever.
    const controller = typeof AbortController !== 'undefined' ? new AbortController() : null;
    const timeoutMs = Number(options.timeoutMs) > 0 ? Number(options.timeoutMs) : 15000;
    let timeoutId = null;
    if (controller) timeoutId = setTimeout(() => controller.abort(), timeoutMs);
    try {
      const response = await fetch(`${API_BASE}${path}`, {
        method: options.method || 'GET', credentials: 'include',
        headers: { ...(options.body ? { 'Content-Type': 'application/json' } : {}), ...(options.headers || {}) },
        body: options.body ? JSON.stringify(options.body) : undefined, cache: 'no-store',
        ...(controller ? { signal: controller.signal } : {})
      });
      const data = await response.json().catch(() => ({}));
      if (!response.ok) { const base = data.error || data.message || `Request failed (${response.status})`; const detail = data.detail ? ` — ${String(data.detail).slice(0,180)}` : ''; const error = new Error(`${base}${detail}`); error.status = response.status; error.serverDetail = data.detail || ''; throw error; }
      return data;
    } catch (error) {
      if (error && error.name === 'AbortError') throw new Error('The Tiny Toes server did not respond in time. Check your connection and try again. Your saved school records remain on this device.');
      throw error;
    } finally {
      if (timeoutId) clearTimeout(timeoutId);
    }
  }

  function toUiUser(apiUser) {
    if (!apiUser) return null;
    const role = roleToUi[apiUser.role];
    if (!role) throw new Error('This account role does not yet have an integrated workspace. Sign-in has been stopped to prevent access to the wrong dashboard.');
    return {
      id: apiUser.id, name: apiUser.full_name, title: apiUser.email || apiUser.username,
      username: apiUser.username, role, backendRole: apiUser.role,
      branchId: apiUser.branch_id || 'all', learnerId: apiUser.learner_id || null,
      active: apiUser.active !== false
    };
  }


  async function privateCacheGet(key) {
    const db = await openDb();
    return withLocalTimeout(new Promise((resolve, reject) => {
      let tx;
      try { tx = db.transaction(PRIVATE_STORE, 'readonly'); }
      catch (error) { reject(error); return; }
      const req = tx.objectStore(PRIVATE_STORE).get(key);
      req.onsuccess = () => resolve(req.result || null);
      req.onerror = () => reject(req.error || new Error('Could not read secure offline cache.'));
      tx.onabort = () => reject(tx.error || new Error('Secure offline cache read was interrupted.'));
    }), 'Secure offline storage did not respond. Checking the local backup instead.');
  }
  async function privateCachePut(value) {
    const db = await openDb();
    return withLocalTimeout(new Promise((resolve, reject) => {
      let tx;
      try { tx = db.transaction(PRIVATE_STORE, 'readwrite'); }
      catch (error) { reject(error); return; }
      tx.objectStore(PRIVATE_STORE).put(value);
      tx.oncomplete = resolve;
      tx.onerror = () => reject(tx.error || new Error('Could not save secure offline cache.'));
      tx.onabort = () => reject(tx.error || new Error('Secure offline cache save was interrupted.'));
    }), 'Secure offline storage did not finish saving. The existing records were not cleared.');
  }
  function localPrivateCachePut(value) {
    try {
      localStorage.setItem('tinytoesPrivate:' + value.key, JSON.stringify(value));
      return true;
    } catch (error) {
      return false;
    }
  }
  function localPrivateCacheGet(key) {
    try {
      const value = localStorage.getItem('tinytoesPrivate:' + key);
      return value ? JSON.parse(value) : null;
    } catch (error) {
      return null;
    }
  }
  async function readPrivateCache(key) {
    try {
      const value = await privateCacheGet(key);
      if (value) return value;
    } catch (error) {
      // Continue to the second persistent store if IndexedDB is unavailable.
    }
    return localPrivateCacheGet(key);
  }
  async function deriveOfflineVerifier(password, salt) {
    if (!crypto.subtle) throw new Error('Secure offline sign-in is not supported on this device.');
    const material = await crypto.subtle.importKey('raw', new TextEncoder().encode(password), 'PBKDF2', false, ['deriveBits']);
    const bits = await crypto.subtle.deriveBits({ name: 'PBKDF2', salt, iterations: 100000, hash: 'SHA-256' }, material, 256);
    return Array.from(new Uint8Array(bits), byte => byte.toString(16).padStart(2, '0')).join('');
  }
  function offlineAuthKeys(username, user) {
    const values = [username, user && user.username, user && user.email, user && user.title];
    return [...new Set(values.map(value => String(value || '').trim().toLowerCase()).filter(Boolean))]
      .map(value => 'auth:' + value);
  }
  async function rememberOfflineLogin(username, password, user) {
    const keys = offlineAuthKeys(username, user);
    if (!keys.length) throw new Error('The signed-in account did not provide a usable username for offline verification.');
    const salt = crypto.getRandomValues(new Uint8Array(16));
    const verifier = await deriveOfflineVerifier(password, salt);
    const base = {
      salt: Array.from(salt), verifier, user,
      verified_at: Date.now(), expires_at: Date.now() + 7 * 24 * 60 * 60 * 1000
    };
    // Store aliases for the exact login identifier and the canonical username returned by the server.
    for (const key of keys) {
      const entry = { ...base, key };
      let indexedDbSaved = false;
      try { await privateCachePut(entry); indexedDbSaved = true; } catch (error) {}
      const localSaved = localPrivateCachePut(entry);
      if (!indexedDbSaved && !localSaved) {
        throw new Error('Both browser offline storage methods refused this device. Check that site data is allowed and device storage is not full.');
      }
    }
    for (const key of keys) {
      const saved = await readPrivateCache(key);
      if (!saved || saved.verifier !== verifier || !saved.user || String(saved.user.id) !== String(user.id)) {
        throw new Error('Offline verification could not be confirmed in this browser for account key ' + key.slice(5) + '. Allow site storage for Tiny Toes, then sign in online again.');
      }
    }
    return true;
  }
  async function loginOffline(username, password) {
    const keys = offlineAuthKeys(username, null);
    let cached = null;
    for (const key of keys) {
      cached = await readPrivateCache(key);
      if (cached && cached.user && cached.salt && cached.verifier) break;
    }
    if (!cached || !cached.user || !cached.salt || !cached.verifier) {
      throw new Error('No offline verification record was found for the entered login on this device. Online sign-in must save a record under this login identifier first.');
    }
    if (cached.expires_at < Date.now()) throw new Error('Offline sign-in has expired. Connect to the internet and sign in again to refresh access.');
    const attempt = await deriveOfflineVerifier(password, new Uint8Array(cached.salt));
    if (attempt !== cached.verifier) throw new Error('Incorrect username or password.');
    if (cached.user.active === false) throw new Error('This account is inactive. Connect to the internet to verify its current status.');
    return cached.user;
  }
  async function cacheWorkspace(user, snapshot) {
    const entry = { key: 'workspace:' + user.id, saved_at: Date.now(), snapshot };
    try { await privateCachePut(entry); } catch (storageError) {}
    try { localStorage.setItem('tinytoesPrivate:' + entry.key, JSON.stringify(entry)); } catch (storageError) {}
  }
  async function cachedWorkspace(user) {
    const cached = await readPrivateCache('workspace:' + user.id);
    if (!cached || !cached.snapshot) throw new Error('No saved school data was found on this device. Sign in online to reload the workspace. Existing offline operations have not been deleted.');
    return mergePendingWorkspace(cached.snapshot);
  }

  async function mergePendingWorkspace(snapshot) {
    const merged = {
      ...snapshot,
      branches: [...(snapshot.branches || [])],
      learners: [...(snapshot.learners || [])],
      receipts: [...(snapshot.receipts || [])],
      attendance: [...(snapshot.attendance || [])],
      careLogs: [...(snapshot.careLogs || [])],
      notices: [...(snapshot.notices || [])],
      expenses: [...(snapshot.expenses || [])],
      lessonPlans: [...(snapshot.lessonPlans || [])],
      parentMessages: [...(snapshot.parentMessages || [])],
      transport: [...(snapshot.transport || [])],
      feeCredits: [...(snapshot.feeCredits || [])],
      creditAccounts: [...(snapshot.creditAccounts || [])],
      receptionRecords: [...(snapshot.receptionRecords || [])],
      receptionAlerts: [...(snapshot.receptionAlerts || [])]
    };
    const targets = {
      learner: 'learners', receipt: 'receipts', attendance: 'attendance',
      care_log: 'careLogs', notice: 'notices', expense: 'expenses',
      lesson_plan: 'lessonPlans', parent_message: 'parentMessages', transport: 'transport',
      fee_credit: 'feeCredits', credit_account: 'creditAccounts', reception_record: 'receptionRecords', reception_alert: 'receptionAlerts'
    };
    // If IndexedDB is temporarily unavailable, keep the cached snapshot readable.
    // The operation queue is left untouched and will be retried when storage recovers.
    let queue = [];
    try { queue = await pending(); } catch (storageError) {}
    for (const op of queue) {
      const target = targets[op.entity_type];
      if (!target) continue;
      const list = merged[target];
      const id = String(op.record_id);
      const index = list.findIndex(item => String(item.id) === id);
      if (op.action === 'delete') {
        if (index >= 0) list.splice(index, 1);
        continue;
      }
      let record;
      if (op.entity_type === 'learner') {
        record = mapLearner({ ...(op.data || {}), id, branch_id: op.branch_id || (op.data || {}).branch_id });
      } else {
        record = { ...(op.data || {}), id, branchId: op.branch_id || (op.data || {}).branchId };
        if (op.entity_type === 'attendance') {
          record.status = ({ present: 'Present', absent: 'Absent', late: 'Late', excused: 'Absent' })[String(record.status || '').toLowerCase()] || record.status || 'Unmarked';
        }
      }
      if (index >= 0) list[index] = { ...list[index], ...record };
      else list.push(record);
    }
    return merged;
  }


  async function login(username, password) {
    let user;
    try {
      const result = await request('/api/login', { method: 'POST', body: { username, password } });
      user = toUiUser(result.user);
      try {
        await rememberOfflineLogin(username, password, user);
        user.offlineVerificationSaved = true;
        user.offlineVerificationError = '';
      } catch (cacheError) {
        user.offlineVerificationSaved = false;
        user.offlineVerificationError = cacheError && cacheError.message ? cacheError.message : 'Browser storage could not save offline verification.';
      }
    } catch (error) {
      if (error && error.status) throw error;
      // Do not silently switch to offline authentication while the device reports an internet connection.
      // This keeps API/network failures visible instead of misreporting them as a missing offline record.
      if (navigator.onLine) {
        throw new Error('The phone is online, but Tiny Toes could not reach its sign-in server. Check the connection to the preview server and try again. Your offline records have not been changed.');
      }
      user = await loginOffline(username, password);
    }
    try { localStorage.setItem('tinytoesLastAccount', String(username).trim().toLowerCase()); localStorage.removeItem('tinytoesSignedOutLocally'); } catch (storageError) {}
    try { sessionStorage.removeItem('tinytoesSignedOut'); } catch (storageError) {}
    return user;
  }
  async function restoreOfflineSession() {
    let username = '';
    try { username = localStorage.getItem('tinytoesLastAccount') || ''; } catch (storageError) {}
    if (!username) return null;
    const cached = await readPrivateCache('auth:' + username);
    if (!cached || !cached.user || cached.expires_at < Date.now() || cached.user.active === false) return null;
    return cached.user;
  }
  function clearLastAccount() {
    try { localStorage.removeItem('tinytoesLastAccount'); } catch (storageError) {}
  }
  async function me() {
    try { const result = await request('/api/me'); return toUiUser(result.user); }
    catch (error) { if (/401|unauthor/i.test(error.message)) return null; throw error; }
  }
  async function registerPushToken(token, platform = 'web') {
    if (!token || !['web', 'android'].includes(platform)) throw new Error('A valid push token and platform are required.');
    return request('/api/push/register', { method: 'POST', body: { token: String(token), platform } });
  }
  async function sendPushTest() { return request('/api/push/test', { method: 'POST', body: {} }); }
  async function unregisterPushToken(token) {
    if (!token) return { ok: true };
    return request('/api/push/unregister', { method: 'POST', body: { token: String(token) } });
  }
  async function logout() { return request('/api/logout', { method: 'POST', body: {} }); }

  async function enqueue(entity_type, record_id, action, branch_id, data) {
    if (!['upsert', 'delete'].includes(action)) throw new Error('Unsupported offline operation.');
    const op = {
      op_id: crypto.randomUUID ? crypto.randomUUID() : `op-${Date.now()}-${Math.random().toString(36).slice(2)}`,
      entity_type, record_id: String(record_id), action, branch_id: branch_id || null,
      data: data || {}, client_updated_at: new Date().toISOString(), created_at: Date.now()
    };
    const db = await openDb();
    await new Promise((resolve, reject) => {
      const tx = db.transaction(STORE, 'readwrite');
      tx.objectStore(STORE).add(op);
      tx.oncomplete = resolve;
      tx.onerror = () => reject(tx.error || new Error('Could not save offline operation.'));
      tx.onabort = () => reject(tx.error || new Error('Offline save was interrupted.'));
    });
    return op;
  }

  async function pending() {
    const db = await openDb();
    return withLocalTimeout(new Promise((resolve, reject) => {
      let tx;
      try { tx = db.transaction(STORE, 'readonly'); }
      catch (error) { reject(error); return; }
      const req = tx.objectStore(STORE).getAll();
      req.onsuccess = () => resolve((req.result || []).sort((a, b) => a.created_at - b.created_at));
      req.onerror = () => reject(req.error || new Error('Could not read offline queue.'));
      tx.onabort = () => reject(tx.error || new Error('Offline queue read was interrupted.'));
    }), 'The offline queue did not respond. Your queued records have not been changed.'); 
  }

  async function discardPending(opId) {
    if (!opId) return;
    const db = await openDb();
    await withLocalTimeout(new Promise((resolve, reject) => {
      let tx;
      try { tx = db.transaction(STORE, 'readwrite'); }
      catch (error) { reject(error); return; }
      tx.objectStore(STORE).delete(String(opId));
      tx.oncomplete = resolve;
      tx.onerror = () => reject(tx.error || new Error('Could not remove the rejected operation.'));
      tx.onabort = () => reject(tx.error || new Error('Removing the rejected operation was interrupted.'));
    }), 'The rejected operation could not be removed from the offline queue.');
  }

  async function acknowledge(opIds) {
    if (!Array.isArray(opIds) || !opIds.length) return;
    const db = await openDb();
    await withLocalTimeout(new Promise((resolve, reject) => {
      let tx;
      try { tx = db.transaction(STORE, 'readwrite'); }
      catch (error) { reject(error); return; }
      const store = tx.objectStore(STORE);
      opIds.forEach(id => store.delete(id));
      tx.oncomplete = resolve;
      tx.onerror = () => reject(tx.error || new Error('Could not acknowledge synced operations.'));
      tx.onabort = () => reject(tx.error || new Error('Sync acknowledgement was interrupted.'));
    }), 'Sync acknowledgement storage did not respond. Remaining queued records were kept.');
  }

  async function flushQueueOnce() {
    if (!navigator.onLine) return { online: false, pending: (await pending()).length };
    const queue = await pending();
    if (!queue.length) return { online: true, pending: 0, accepted: 0 };
    let accepted = 0;
    for (let i = 0; i < queue.length; i += 100) {
      const batch = queue.slice(i, i + 100);
      const result = await request('/api/sync/push', { method: 'POST', body: { operations: batch } });
      const skippedIds = new Set((result.skipped || []).map(item => item.op_id));
      const ack = batch.filter(op => !skippedIds.has(op.op_id)).map(op => op.op_id);
      if (ack.length !== Number(result.accepted || 0) + Number(result.duplicates || 0)) break;
      if (ack.length) await acknowledge(ack);
      accepted += Number(result.accepted || 0);
      if (skippedIds.size) {
        const first = (result.skipped || []).find(item => skippedIds.has(item.op_id));
        throw new Error((first && first.error ? 'Sync blocked: ' + first.error : 'Sync blocked: the server rejected one or more queued records.') + (first && first.op_id ? ' [op_id:' + first.op_id + ']' : ''));
      }
      if (ack.length !== batch.length) throw new Error('Sync incomplete: the server did not confirm every queued record. They remain safely stored.');
    }
    return { online: true, pending: (await pending()).length, accepted };
  }

  async function flushQueue() {
    if (flushInFlight) return flushInFlight;
    flushInFlight = flushQueueOnce().finally(() => { flushInFlight = null; });
    return flushInFlight;
  }

  async function pull(cursor = null, branchId = null, since = null) {
    const params = new URLSearchParams();
    if (branchId) params.set('branch_id', String(branchId));
    if (since) params.set('since', String(since));
    if (cursor) {
      if (typeof cursor !== 'object' || !cursor.updated_at || !cursor.entity_type || !cursor.record_id) {
        throw new Error('Invalid sync pagination cursor.');
      }
      params.set('cursor_updated_at', cursor.updated_at);
      params.set('cursor_entity_type', cursor.entity_type);
      params.set('cursor_record_id', cursor.record_id);
    }
    const suffix = params.toString() ? `?${params.toString()}` : '';
    return request(`/api/sync/pull${suffix}`);
  }

  async function syncDown(branchId = null, since = null) {
    if (!navigator.onLine) return { online: false, received: 0, pending: (await pending()).length };
    const db = await openDb();
    let cursor = null, received = 0, pages = 0, hasMore = true;
    while (hasMore) {
      const page = await pull(cursor, branchId, since);
      const records = Array.isArray(page.records) ? page.records : [];
      if (records.length) {
        await withLocalTimeout(new Promise((resolve, reject) => {
          let tx;
          try { tx = db.transaction(RECORD_STORE, 'readwrite'); }
          catch (error) { reject(error); return; }
          const store = tx.objectStore(RECORD_STORE);
          records.forEach(record => store.put({
            key: `${record.entity_type}:${record.record_id}`,
            entity_type: record.entity_type, record_id: record.record_id,
            branch_id: record.branch_id || null, data: record.data || {},
            revision: Number(record.revision || 0), updated_at: record.updated_at,
            deleted_at: record.deleted_at || null
          }));
          tx.oncomplete = resolve;
          tx.onerror = () => reject(tx.error || new Error('Could not save downloaded records.'));
          tx.onabort = () => reject(tx.error || new Error('Record download was interrupted.'));
        }), 'Downloaded records could not be committed to local storage. Existing records and pending work were kept.');
        received += records.length;
      }
      pages++;
      hasMore = page.has_more === true;
      cursor = page.next_cursor || null;
      if (hasMore && !cursor) throw new Error('Server reported another page without a valid cursor; downloaded records were retained.');
      if (pages > 10000) throw new Error('Sync stopped after an unusually large number of pages.');
    }
    return { online: true, received, pages, pending: (await pending()).length };
  }

  async function cachedRecords(entityType = null, branchId = null) {
    const db = await openDb();
    let timer;
    try {
      return await Promise.race([
        new Promise((resolve, reject) => {
          let tx;
          try { tx = db.transaction(RECORD_STORE, 'readonly'); }
          catch (error) { reject(error); return; }
          const req = tx.objectStore(RECORD_STORE).getAll();
          req.onsuccess = () => resolve((req.result || []).filter(record =>
            (!entityType || record.entity_type === entityType) &&
            (!branchId || record.branch_id === branchId)
          ));
          req.onerror = () => reject(req.error || new Error('Could not read downloaded records.'));
          tx.onabort = () => reject(tx.error || new Error('Downloaded records read was interrupted.'));
        }),
        new Promise((_, reject) => { timer = setTimeout(() => reject(new Error('Saved school records did not respond. Your stored data has not been deleted.')), 8000); })
      ]);
    } finally { if (timer) clearTimeout(timer); }
  }

  async function voidSettings() { return request('/api/void-settings'); }
  async function updateVoidSettings(auto_limit_minor) { return request('/api/void-settings', { method: 'PATCH', body: { auto_limit_minor } }); }
  async function submitReceiptVoid(receiptId, branchId, reason, requestId) {
    return request('/api/receipts/' + encodeURIComponent(receiptId) + '/void', { method: 'POST', body: { branch_id: branchId, reason, request_id: requestId } });
  }
  async function voidRequests() { const r = await request('/api/void-requests'); return Array.isArray(r.requests) ? r.requests : []; }
  async function decideVoidRequest(requestId, approved, reason) {
    return request('/api/void-requests/' + encodeURIComponent(requestId) + '/decision', { method: 'POST', body: { approved, reason } });
  }

  async function branches() { const r = await request('/api/branches'); return Array.isArray(r.branches) ? r.branches : []; }
  async function createBranch(data) { return request('/api/branches', { method: 'POST', body: data }); }
  async function updateBranch(branchId, data) { return request('/api/branches/' + encodeURIComponent(branchId), { method: 'PATCH', body: data }); }
  async function learners() { const r = await request('/api/learners'); return Array.isArray(r.learners) ? r.learners : []; }
  async function createLearner(data) { return request('/api/learners', { method: 'POST', body: data }); }
  async function users() {
    const r = await request('/api/users');
    const list = Array.isArray(r.users) ? r.users : [];
    // The protected staff list is required for the Admin workspace, but updating
    // the optional offline account cache must never block dashboard entry.
    // Cache writes are best-effort and run independently after the API response.
    getPrivateCacheEntriesByPrefix('auth:').then(entries => {
      for (const entry of entries) {
        if (entry.user && entry.user.role === 'Admin') {
          privateCachePut({ ...entry, admin_users: list }).catch(() => {});
        }
      }
    }).catch(() => {});
    return list;
  }
  async function cachedUsers(user) {
    const entry = await privateCacheGet('auth:' + String(user.username || '').trim().toLowerCase());
    return entry && Array.isArray(entry.admin_users) ? entry.admin_users : [];
  }
  async function getPrivateCacheEntriesByPrefix(prefix) {
    const db = await openDb();
    let timer;
    try {
      return await Promise.race([
        new Promise((resolve, reject) => {
          let tx;
          try { tx = db.transaction(PRIVATE_STORE, 'readonly'); }
          catch (error) { reject(error); return; }
          const req = tx.objectStore(PRIVATE_STORE).getAll();
          req.onsuccess = () => resolve((req.result || []).filter(item => String(item.key || '').startsWith(prefix)));
          req.onerror = () => reject(req.error || new Error('Could not read secure offline cache.'));
          tx.onabort = () => reject(tx.error || new Error('Secure offline cache read was interrupted.'));
        }),
        new Promise((_, reject) => { timer = setTimeout(() => reject(new Error('Secure account cache did not respond. You can sign in again; saved school records were not deleted.')), 8000); })
      ]);
    } finally { if (timer) clearTimeout(timer); }
  }
  async function createUser(data) { return request('/api/users', { method: 'POST', body: data }); }
  async function updateUser(userId, data) { return request('/api/users/' + encodeURIComponent(userId), { method: 'PATCH', body: data }); }
  async function attendance(date, branchId) {
    const params = new URLSearchParams();
    if (date) params.set('date', date);
    if (branchId) params.set('branch_id', branchId);
    return request('/api/attendance' + (params.toString() ? '?' + params.toString() : ''));
  }
  async function saveAttendance(data) { return request('/api/attendance', { method: 'POST', body: data }); }

  function mapBranch(row) {
    const name = String(row.name || 'Branch').trim();
    const shortCode = name.split(/\s+/).filter(Boolean).slice(0, 3).map(part => part[0]).join('').toUpperCase().slice(0, 4) || 'BR';
    const address = String(row.address || '');
    const addressParts = address.split(',').map(part => part.trim()).filter(Boolean);
    return {
      id: row.id, name, shortCode, address1: addressParts[0] || '', address2: addressParts.slice(1).join(', '),
      phone: row.phone || '', email: row.email || '',
      nextReceiptNo: '0001', active: row.status === 'active'
    };
  }

  function mapLearner(row) {
    const feeSource = row.categoryFeesCents && typeof row.categoryFeesCents === 'object'
      ? row.categoryFeesCents : (row.category_fees_cents && typeof row.category_fees_cents === 'object' ? row.category_fees_cents : {});
    const categoryFeesCents = {
      schoolFees: Math.max(0, Math.round(Number(feeSource.schoolFees) || 0)),
      uniforms: Math.max(0, Math.round(Number(feeSource.uniforms) || 0)),
      registrations: Math.max(0, Math.round(Number(feeSource.registrations) || 0)),
      meals: Math.max(0, Math.round(Number(feeSource.meals) || 0)),
      sportsFee: Math.max(0, Math.round(Number(feeSource.sportsFee) || 0))
    };
    return {
      id: row.id, branchId: row.branch_id || row.branchId, name: row.full_name || row.name || '',
      group: row.class_name || row.group || 'Unassigned', guardian: row.guardian_name || row.guardian || '',
      phone: row.guardian_phone || row.phone || '', dateOfBirth: row.date_of_birth || row.dateOfBirth || '',
      enrollmentDate: row.enrollment_date || row.enrollmentDate || '', notes: row.notes || '',
      active: row.status ? row.status === 'active' : row.active !== false,
      termFeeCents: Math.max(0, Math.round(Number(row.termFeeCents ?? row.term_fee_cents) || 0)),
      categoryFeesCents,
      termFeesByPeriod: row.termFeesByPeriod && typeof row.termFeesByPeriod === 'object' ? row.termFeesByPeriod : {}
    };
  }

  async function workspaceSnapshot(user) {
    if (!user) throw new Error('A verified account is required to load school data.');
    if (!navigator.onLine) {
      const cached = await cachedWorkspace(user);
      return { ...cached, sync: { ...(cached.sync || {}), online: false, pending: (await pending()).length } };
    }

    // Bound the complete online restore, not just each individual HTTP request.
    // A slow or interrupted multi-page download must not hold the restoring screen forever.
    const loadOnlineSnapshot = async () => {
      const [branchRows, learnerRows] = await Promise.all([branches(), learners()]);
      const branchList = branchRows.map(mapBranch);
      const sync = await syncDown(user.branchId && user.branchId !== 'all' ? user.branchId : null);
      const records = await cachedRecords(null, user.branchId && user.branchId !== 'all' ? user.branchId : null);
      const live = records.filter(record => !record.deleted_at);
      const learnerMetadata = new Map(live
        .filter(record => record.entity_type === 'learner')
        .map(record => [String(record.record_id), record.data || {}]));
      const mappedLearners = learnerRows.map(row => mapLearner({
        ...row, ...(learnerMetadata.get(String(row.id)) || {}),
        id: row.id, branch_id: row.branch_id
      }));
      const baseLearnerIds = new Set(mappedLearners.map(learner => String(learner.id)));
      live.filter(record => record.entity_type === 'learner').forEach(record => {
        const id = String(record.record_id);
        if (!baseLearnerIds.has(id)) {
          mappedLearners.push(mapLearner({
            ...(record.data || {}), id, branch_id: record.branch_id
          }));
          baseLearnerIds.add(id);
        }
      });
      const learnerList = user.role === 'Parent'
        ? mappedLearners.filter(learner => learner.id === user.learnerId)
        : mappedLearners;
      const byType = type => live.filter(record => record.entity_type === type).map(record => record.data);
      const snapshot = {
        branches: branchList, learners: learnerList,
        receipts: byType('receipt'), attendance: byType('attendance'),
        careLogs: byType('care_log'), notices: byType('notice'),
        expenses: byType('expense'), lessonPlans: byType('lesson_plan'),
        parentMessages: byType('parent_message'), transport: byType('transport'),
        feeCredits: byType('fee_credit'), creditAccounts: byType('credit_account'), receptionRecords: byType('reception_record'), receptionAlerts: byType('reception_alert'), sync
      };
      const mergedSnapshot = await mergePendingWorkspace(snapshot);
      try { await cacheWorkspace(user, mergedSnapshot); }
      catch (cacheError) { /* Keep the online workspace available; offline cache may be unavailable on this device. */ }
      return mergedSnapshot;
    };

    let deadlineId;
    try {
      return await Promise.race([
        loadOnlineSnapshot(),
        new Promise((_, reject) => {
          deadlineId = setTimeout(() => reject(new Error('Workspace restore timed out while downloading school data.')), 25000);
        })
      ]);
    } catch (onlineError) {
      // Preserve access when a previously cached workspace is available. Pending local
      // operations are merged into that cache and are never cleared by this fallback.
      try {
        const cached = await cachedWorkspace(user);
        return {
          ...cached,
          sync: { ...(cached.sync || {}), online: false, pending: (await pending()).length },
          restoreNotice: 'Showing saved school data while the server connection recovers.'
        };
      } catch (cacheError) {
        throw onlineError;
      }
    } finally {
      if (deadlineId) clearTimeout(deadlineId);
    }
  }

  async function issuePickupQr(pickupRecordId, expiresInHours = 24) {
    if (!pickupRecordId) throw new Error('Select an approved pickup record first.');
    return request('/api/pickup-qr/issue', { method: 'POST', body: { pickup_record_id: String(pickupRecordId), expires_in_hours: expiresInHours } });
  }
  async function verifyPickupQr(token, pin) {
    if (!token || !/^\d{6}$/.test(String(pin || ''))) throw new Error('Enter the QR token and the six-digit pickup PIN.');
    return request('/api/pickup-qr/verify', { method: 'POST', body: { token: String(token).trim(), pin: String(pin) } });
  }
  async function revokePickupQr(pickupRecordId) {
    if (!pickupRecordId) throw new Error('Select a pickup record first.');
    return request('/api/pickup-qr/revoke', { method: 'POST', body: { pickup_record_id: String(pickupRecordId) } });
  }


  async function branchPerformance() { return request('/api/admin/branch-performance'); }
  async function weeklyBranchReviews() { return request('/api/admin/weekly-reviews'); }
  async function markWeeklyBranchReviewRead(id) {
    if (!id) return { ok: true };
    return request('/api/admin/weekly-reviews/' + encodeURIComponent(String(id)) + '/read', { method: 'POST', body: {} });
  }
  window.TinyToesAPI = Object.freeze({
    API_BASE, request, connectionTest, login, me, logout, registerPushToken, unregisterPushToken, sendPushTest, restoreOfflineSession, clearLastAccount,
    branches, createBranch, updateBranch, mapBranch, learners, createLearner, users, cachedUsers, createUser, updateUser,
    attendance, saveAttendance, voidSettings, updateVoidSettings, submitReceiptVoid, voidRequests, decideVoidRequest, workspaceSnapshot, enqueue, pending, discardPending, flushQueue, pull, syncDown, cachedRecords,
    issuePickupQr, verifyPickupQr, revokePickupQr, branchPerformance, weeklyBranchReviews, markWeeklyBranchReviewRead,
    isOnline: () => navigator.onLine
  });
  window.addEventListener('online', () => window.dispatchEvent(new CustomEvent('tinytoes:connectivity', { detail: { online: true } })));
  window.addEventListener('offline', () => window.dispatchEvent(new CustomEvent('tinytoes:connectivity', { detail: { online: false } })));
})();