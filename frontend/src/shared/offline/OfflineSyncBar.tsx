import { useCallback, useEffect, useState } from 'react';
import { History, RefreshCw, Wifi, WifiOff } from 'lucide-react';
import { Modal } from '../../components/ui/Modal';
import { StatusBadge } from '../ui/StatusBadge';
import {
  type OfflineQueueItem,
  type OfflineSyncHistoryItem,
  flushOfflineQueue,
  listOfflineSyncHistory,
  listPendingOfflineItems,
  subscribeOfflineQueue,
} from './offlineQueue';

export function OfflineSyncBar() {
  const [online, setOnline] = useState(() =>
    typeof navigator !== 'undefined' ? navigator.onLine : true
  );
  const [pending, setPending] = useState<OfflineQueueItem[]>([]);
  const [history, setHistory] = useState<OfflineSyncHistoryItem[]>([]);
  const [syncing, setSyncing] = useState(false);
  const [modalOpen, setModalOpen] = useState(false);

  const refreshState = useCallback(async () => {
    const [p, h] = await Promise.all([
      listPendingOfflineItems(),
      listOfflineSyncHistory(),
    ]);
    setPending(p);
    setHistory(h);
  }, []);

  const handleSyncNow = useCallback(async () => {
    setSyncing(true);
    try {
      await flushOfflineQueue();
      await refreshState();
    } finally {
      setSyncing(false);
    }
  }, [refreshState]);

  useEffect(() => {
    void refreshState();
    const unsub = subscribeOfflineQueue(() => {
      void refreshState();
    });
    const onOnline = () => {
      setOnline(true);
      void handleSyncNow();
    };
    const onOffline = () => setOnline(false);

    window.addEventListener('online', onOnline);
    window.addEventListener('offline', onOffline);
    return () => {
      unsub();
      window.removeEventListener('online', onOnline);
      window.removeEventListener('offline', onOffline);
    };
  }, [refreshState, handleSyncNow]);

  return (
    <>
      <div className="flex items-center gap-1.5">
        <button
          type="button"
          onClick={() => setModalOpen(true)}
          aria-label="Offline sync status"
          className={`inline-flex items-center gap-1.5 rounded-lg border px-2.5 py-1.5 text-xs font-semibold transition ${
            !online
              ? 'border-amber-300 bg-amber-50 text-amber-800'
              : pending.length > 0
                ? 'border-indigo-200 bg-indigo-50 text-indigo-700'
                : 'border-[#E2E8F0] bg-white text-[#64748B] hover:text-[#0F172A]'
          }`}
        >
          {online ? (
            <Wifi className="h-3.5 w-3.5 text-emerald-600" aria-hidden="true" />
          ) : (
            <WifiOff className="h-3.5 w-3.5 text-amber-600" aria-hidden="true" />
          )}
          <span className="hidden xl:inline">{online ? 'Online' : 'Offline'}</span>
          {pending.length > 0 && (
            <span className="rounded-full bg-indigo-600 px-1.5 py-0.5 text-[10px] font-bold text-white">
              {pending.length}
            </span>
          )}
        </button>

        {online && pending.length > 0 && (
          <button
            type="button"
            disabled={syncing}
            onClick={() => void handleSyncNow()}
            aria-label="Sync pending offline records"
            className="inline-flex items-center gap-1 rounded-lg bg-indigo-600 px-2.5 py-1.5 text-xs font-semibold text-white hover:bg-indigo-700 disabled:opacity-60"
          >
            <RefreshCw className={`h-3 w-3 ${syncing ? 'animate-spin' : ''}`} />
            <span className="hidden md:inline">Sync</span>
          </button>
        )}
      </div>

      <Modal
        open={modalOpen}
        onClose={() => setModalOpen(false)}
        title="Offline Mode & Synchronisation Queue"
        description="Attendance marks, Daily Study drafts, and Homework updates saved offline sync automatically when back online."
      >
        <div className="space-y-4 text-xs">
          <div className="flex items-center justify-between rounded-lg border border-slate-200 bg-slate-50 p-3">
            <div className="flex items-center gap-2">
              <StatusBadge tone={online ? 'present' : 'late'}>
                {online ? 'Online' : 'Offline Mode'}
              </StatusBadge>
              <span className="font-semibold text-slate-700">
                {pending.length} pending item(s)
              </span>
            </div>
            {online && pending.length > 0 && (
              <button
                type="button"
                disabled={syncing}
                onClick={() => void handleSyncNow()}
                className="inline-flex items-center gap-1 rounded-md bg-indigo-600 px-3 py-1.5 font-semibold text-white"
              >
                <RefreshCw className="h-3 w-3" />
                Sync Now
              </button>
            )}
          </div>

          {pending.length > 0 && (
            <div className="space-y-1.5">
              <div className="font-semibold text-slate-800">Queued Offline Operations</div>
              {pending.map((p) => (
                <div key={p.id} className="rounded border border-amber-200 bg-amber-50 p-2.5 flex justify-between gap-2">
                  <div>
                    <div className="font-semibold text-slate-900">{p.label}</div>
                    <div className="text-[11px] text-slate-500 font-mono">
                      Retries: {p.retryCount} {p.lastError ? `• ${p.lastError}` : ''}
                    </div>
                  </div>
                  <StatusBadge tone="late">QUEUED</StatusBadge>
                </div>
              ))}
            </div>
          )}

          <div className="space-y-1.5">
            <div className="flex items-center gap-1.5 font-semibold text-slate-800">
              <History className="h-3.5 w-3.5 text-slate-500" />
              Synchronisation History
            </div>
            {history.length === 0 ? (
              <p className="text-slate-500">No offline sync events recorded yet.</p>
            ) : (
              <div className="space-y-1.5 max-h-48 overflow-y-auto">
                {history.map((h) => (
                  <div key={h.id} className="rounded border border-slate-200 bg-white px-2.5 py-2 flex justify-between gap-2">
                    <div>
                      <div className="font-semibold text-slate-800">{h.label}</div>
                      {h.detail && <div className="text-[11px] text-slate-500">{h.detail}</div>}
                    </div>
                    <StatusBadge
                      tone={
                        h.status === 'SYNCED'
                          ? 'present'
                          : h.status === 'CONFLICT' || h.status === 'FAILED'
                            ? 'absent'
                            : 'neutral'
                      }
                    >
                      {h.status}
                    </StatusBadge>
                  </div>
                ))}
              </div>
            )}
          </div>
        </div>
      </Modal>
    </>
  );
}
