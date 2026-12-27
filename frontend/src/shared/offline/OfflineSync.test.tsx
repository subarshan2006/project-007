import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { OfflineSyncBar } from './OfflineSyncBar';
import {
  enqueueOfflineOperation,
  flushOfflineQueue,
  listOfflineSyncHistory,
  listPendingOfflineItems,
} from './offlineQueue';

describe('Sprint F8 — Offline Queue & Conflict/Duplicate Synchronisation', () => {
  beforeEach(() => {
    window.localStorage.clear();
  });

  it('deduplicates superseded attendance marks offline and syncs cleanly on reconnection', async () => {
    // 1. Mark ABSENT offline
    await enqueueOfflineOperation({
      dedupKey: 'attendance:sess-1',
      operationType: 'ATTENDANCE_BULK',
      label: 'Session 1 initial ABSENT mark',
      endpoint: '/api/v1/attendance/sessions/sess-1/draft',
      method: 'POST',
      payload: { entries: [{ studentId: 's-1', status: 'ABSENT' }] },
    });

    // 2. Correct to PRESENT while still offline -> supersedes old ABSENT entry!
    await enqueueOfflineOperation({
      dedupKey: 'attendance:sess-1',
      operationType: 'ATTENDANCE_BULK',
      label: 'Session 1 corrected PRESENT mark',
      endpoint: '/api/v1/attendance/sessions/sess-1/draft',
      method: 'POST',
      payload: { entries: [{ studentId: 's-1', status: 'PRESENT' }] },
    });

    // 3. Also save Daily Study draft offline
    await enqueueOfflineOperation({
      dedupKey: 'daily-study:b-1:2026-12-27:MESSAGE_NLP',
      operationType: 'DAILY_STUDY_DRAFT',
      label: 'Daily Study draft (2 students)',
      endpoint: '/api/v1/session-updates/students',
      method: 'POST',
      payload: { saveAsDraft: true, entries: [] },
    });

    const pendingBefore = await listPendingOfflineItems();
    expect(pendingBefore.length).toBe(2);
    expect(pendingBefore.some((p) => p.label.includes('corrected PRESENT'))).toBe(true);

    const historyBefore = await listOfflineSyncHistory();
    expect(historyBefore.some((h) => h.status === 'SUPERSEDED')).toBe(true);

    // Stub fetch when back online
    const fetchSpy = vi.fn(async () => new Response(JSON.stringify({ ok: true }), { status: 200 }));
    vi.stubGlobal('fetch', fetchSpy);

    render(<OfflineSyncBar />);
    await waitFor(() => {
      expect(screen.getByText('2')).toBeTruthy();
    });

    const syncResult = await flushOfflineQueue();
    expect(syncResult.synced).toBe(2);
    expect(syncResult.conflicts).toBe(0);
    expect(fetchSpy).toHaveBeenCalledTimes(2);

    const pendingAfter = await listPendingOfflineItems();
    expect(pendingAfter.length).toBe(0);

    fireEvent.click(screen.getByRole('button', { name: /Offline sync status/i }));
    await waitFor(() => {
      expect(screen.getByText(/Offline Mode & Synchronisation Queue/i)).toBeTruthy();
      expect(screen.getAllByText('SYNCED').length).toBe(2);
    });
  });
});
