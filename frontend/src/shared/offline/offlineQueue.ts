import { apiFetch } from '../api/apiClient';

export type OfflineOperationType =
  | 'ATTENDANCE_BULK'
  | 'DAILY_STUDY_DRAFT'
  | 'HOMEWORK_UPDATE';

export interface OfflineQueueItem {
  id: string;
  dedupKey: string;
  operationType: OfflineOperationType;
  label: string;
  endpoint: string;
  method: 'POST' | 'PATCH';
  payload: unknown;
  createdAt: string;
  retryCount: number;
  lastError?: string | null;
}

export interface OfflineSyncHistoryItem {
  id: string;
  operationType: OfflineOperationType;
  label: string;
  status: 'SYNCED' | 'CONFLICT' | 'FAILED' | 'SUPERSEDED';
  detail?: string;
  timestamp: string;
}

const DB_NAME = 'tutorflow_offline_db';
const DB_VERSION = 1;
const STORE_QUEUE = 'pending_queue';
const STORE_HISTORY = 'sync_history';
const LS_QUEUE_KEY = 'tutorflow.offline.queue.v1';
const LS_HISTORY_KEY = 'tutorflow.offline.history.v1';

const listeners = new Set<() => void>();

export function subscribeOfflineQueue(cb: () => void): () => void {
  listeners.add(cb);
  return () => listeners.delete(cb);
}

function notifyListeners() {
  listeners.forEach((cb) => cb());
}

function hasIndexedDb(): boolean {
  return typeof indexedDB !== 'undefined' && !(typeof navigator !== 'undefined' && /jsdom/i.test(navigator.userAgent));
}

function openDb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, DB_VERSION);
    req.onupgradeneeded = () => {
      const db = req.result;
      if (!db.objectStoreNames.contains(STORE_QUEUE)) {
        db.createObjectStore(STORE_QUEUE, { keyPath: 'id' });
      }
      if (!db.objectStoreNames.contains(STORE_HISTORY)) {
        db.createObjectStore(STORE_HISTORY, { keyPath: 'id' });
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}

function readLs<T>(key: string): T[] {
  try {
    const raw = window.localStorage.getItem(key);
    return raw ? (JSON.parse(raw) as T[]) : [];
  } catch {
    return [];
  }
}

function writeLs<T>(key: string, items: T[]) {
  try {
    window.localStorage.setItem(key, JSON.stringify(items));
  } catch {
    // Ignore storage quota errors
  }
}

export async function listPendingOfflineItems(): Promise<OfflineQueueItem[]> {
  if (!hasIndexedDb()) {
    return readLs<OfflineQueueItem>(LS_QUEUE_KEY);
  }
  const db = await openDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_QUEUE, 'readonly');
    const req = tx.objectStore(STORE_QUEUE).getAll();
    req.onsuccess = () => resolve((req.result as OfflineQueueItem[]) || []);
    req.onerror = () => reject(req.error);
  });
}

export async function listOfflineSyncHistory(): Promise<OfflineSyncHistoryItem[]> {
  if (!hasIndexedDb()) {
    return readLs<OfflineSyncHistoryItem>(LS_HISTORY_KEY);
  }
  const db = await openDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_HISTORY, 'readonly');
    const req = tx.objectStore(STORE_HISTORY).getAll();
    req.onsuccess = () => {
      const all = (req.result as OfflineSyncHistoryItem[]) || [];
      all.sort((a, b) => b.timestamp.localeCompare(a.timestamp));
      resolve(all.slice(0, 40));
    };
    req.onerror = () => reject(req.error);
  });
}

async function saveQueueItems(items: OfflineQueueItem[]): Promise<void> {
  if (!hasIndexedDb()) {
    writeLs(LS_QUEUE_KEY, items);
    notifyListeners();
    return;
  }
  const db = await openDb();
  await new Promise<void>((resolve, reject) => {
    const tx = db.transaction(STORE_QUEUE, 'readwrite');
    const store = tx.objectStore(STORE_QUEUE);
    store.clear();
    items.forEach((item) => store.put(item));
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error);
  });
  notifyListeners();
}

async function appendHistoryItem(entry: OfflineSyncHistoryItem): Promise<void> {
  if (!hasIndexedDb()) {
    const curr = readLs<OfflineSyncHistoryItem>(LS_HISTORY_KEY);
    writeLs(LS_HISTORY_KEY, [entry, ...curr].slice(0, 40));
    notifyListeners();
    return;
  }
  const db = await openDb();
  await new Promise<void>((resolve, reject) => {
    const tx = db.transaction(STORE_HISTORY, 'readwrite');
    tx.objectStore(STORE_HISTORY).put(entry);
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error);
  });
  notifyListeners();
}

/**
 * Enqueues an offline tutor operation. If an older unsent operation shares the same `dedupKey`
 * (e.g., an updated Attendance correction for the same session), the older item is superseded so
 * outdated parent alerts cannot fire after reconnection.
 */
export async function enqueueOfflineOperation(input: {
  dedupKey: string;
  operationType: OfflineOperationType;
  label: string;
  endpoint: string;
  method: 'POST' | 'PATCH';
  payload: unknown;
}): Promise<OfflineQueueItem> {
  const existing = await listPendingOfflineItems();
  const superseded = existing.filter((i) => i.dedupKey === input.dedupKey);
  const kept = existing.filter((i) => i.dedupKey !== input.dedupKey);

  for (const oldItem of superseded) {
    await appendHistoryItem({
      id: `hist-${Date.now()}-${Math.random().toString(16).slice(2, 6)}`,
      operationType: oldItem.operationType,
      label: oldItem.label,
      status: 'SUPERSEDED',
      detail: 'Replaced by newer offline edit before sync.',
      timestamp: new Date().toISOString(),
    });
  }

  const nextItem: OfflineQueueItem = {
    id: `off-${Date.now()}-${Math.random().toString(16).slice(2, 7)}`,
    dedupKey: input.dedupKey,
    operationType: input.operationType,
    label: input.label,
    endpoint: input.endpoint,
    method: input.method,
    payload: input.payload,
    createdAt: new Date().toISOString(),
    retryCount: 0,
    lastError: null,
  };

  await saveQueueItems([...kept, nextItem]);
  return nextItem;
}

export async function flushOfflineQueue(): Promise<{
  synced: number;
  conflicts: number;
  failed: number;
}> {
  if (typeof navigator !== 'undefined' && navigator.onLine === false) {
    return { synced: 0, conflicts: 0, failed: 0 };
  }
  const items = await listPendingOfflineItems();
  if (items.length === 0) {
    return { synced: 0, conflicts: 0, failed: 0 };
  }

  let synced = 0;
  let conflicts = 0;
  let failed = 0;
  const remaining: OfflineQueueItem[] = [];

  for (const item of items) {
    try {
      await apiFetch(item.endpoint, {
        method: item.method,
        body: JSON.stringify(item.payload),
      });
      synced++;
      await appendHistoryItem({
        id: `hist-${Date.now()}-${Math.random().toString(16).slice(2, 6)}`,
        operationType: item.operationType,
        label: item.label,
        status: 'SYNCED',
        detail: 'Synchronised cleanly.',
        timestamp: new Date().toISOString(),
      });
    } catch (err: unknown) {
      const status = typeof err === 'object' && err !== null && 'status' in err ? Number((err as { status: number }).status) : 0;
      const msg = err instanceof Error ? err.message : 'Sync failed';
      if (status === 409) {
        conflicts++;
        await appendHistoryItem({
          id: `hist-${Date.now()}-${Math.random().toString(16).slice(2, 6)}`,
          operationType: item.operationType,
          label: item.label,
          status: 'CONFLICT',
          detail: msg,
          timestamp: new Date().toISOString(),
        });
      } else {
        failed++;
        remaining.push({
          ...item,
          retryCount: item.retryCount + 1,
          lastError: msg,
        });
        await appendHistoryItem({
          id: `hist-${Date.now()}-${Math.random().toString(16).slice(2, 6)}`,
          operationType: item.operationType,
          label: item.label,
          status: 'FAILED',
          detail: msg,
          timestamp: new Date().toISOString(),
        });
      }
    }
  }

  await saveQueueItems(remaining);
  return { synced, conflicts, failed };
}

export function isOfflineNetworkError(err: unknown): boolean {
  if (typeof navigator !== 'undefined' && navigator.onLine === false) {
    return true;
  }
  return err instanceof TypeError;
}
