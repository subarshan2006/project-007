import React, { useCallback, useEffect, useState } from 'react';
import { Megaphone, Send } from 'lucide-react';
import { Button } from '../../components/ui/Button';
import { StatusBadge } from '../../shared/ui/StatusBadge';
import {
  type AnnouncementCategory,
  type AnnouncementDto,
  type AnnouncementScope,
  type BatchOption,
  createAnnouncement,
  dispatchDueAnnouncements,
  listAcademicBatchOptions,
  listAnnouncements,
} from '../academics/academicsApi';

export function AnnouncementsWorkspaceView() {
  const [announcements, setAnnouncements] = useState<AnnouncementDto[]>([]);
  const [batches, setBatches] = useState<BatchOption[]>([]);
  const [category, setCategory] = useState<AnnouncementCategory>('GENERAL');
  const [audienceScope, setAudienceScope] = useState<AnnouncementScope>('CENTRE_WIDE');
  const [batchId, setBatchId] = useState('');
  const [title, setTitle] = useState('');
  const [body, setBody] = useState('');
  const [sendNow, setSendNow] = useState(true);
  const [scheduledFor, setScheduledFor] = useState('');
  const [busy, setBusy] = useState(false);
  const [banner, setBanner] = useState<string | null>(null);

  const loadData = useCallback(async () => {
    const [anns, bList] = await Promise.all([listAnnouncements(), listAcademicBatchOptions()]);
    setAnnouncements(anns);
    setBatches(bList);
    if (!batchId && bList.length > 0) setBatchId(bList[0].id);
  }, [batchId]);

  useEffect(() => {
    void loadData();
  }, [loadData]);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setBusy(true);
    setBanner(null);
    try {
      await createAnnouncement({
        category,
        audienceScope,
        batchId: audienceScope === 'BATCH' ? batchId : undefined,
        title,
        messageBody: body,
        dispatchNow: sendNow,
        scheduledFor: !sendNow && scheduledFor ? new Date(scheduledFor).toISOString() : undefined,
      });
      setTitle('');
      setBody('');
      setBanner(sendNow ? 'Announcement sent via WhatsApp respecting guardian preferences.' : 'Announcement scheduled.');
      await loadData();
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-[#0F172A]">Announcements &amp; Notices</h1>
          <p className="text-sm text-[#64748B]">
            Send holiday, timing change, special class, exam, and emergency notices to selected batches or the full centre.
          </p>
        </div>
        <Button
          variant="secondary"
          size="sm"
          disabled={busy}
          onClick={() => {
            setBusy(true);
            void dispatchDueAnnouncements().then(() => loadData()).finally(() => setBusy(false));
          }}
        >
          Process Scheduled Notices
        </Button>
      </div>

      {banner && (
        <div role="alert" className="rounded-lg border border-emerald-200 bg-emerald-50 p-3 text-xs text-emerald-800">
          {banner}
        </div>
      )}

      <div className="grid gap-5 lg:grid-cols-12">
        <form onSubmit={handleSubmit} className="lg:col-span-5 rounded-xl border border-slate-200 bg-white p-5 space-y-3 text-xs">
          <div className="flex items-center gap-2 text-sm font-semibold text-slate-900">
            <Megaphone className="h-4 w-4 text-indigo-600" />
            Create Announcement
          </div>

          <div className="grid grid-cols-2 gap-2">
            <div>
              <label className="block font-semibold mb-1">Category</label>
              <select
                aria-label="Announcement category"
                value={category}
                onChange={(e) => setCategory(e.target.value as AnnouncementCategory)}
                className="w-full rounded border border-slate-300 px-2.5 py-1.5"
              >
                <option value="GENERAL">Holiday / Emergency / Cancellation</option>
                <option value="CLASS_REMINDER">Timing Change / Special Class</option>
                <option value="TEST_ALERT">Exam Schedule</option>
                <option value="ATTENDANCE_ALERT">Attendance Notice</option>
                <option value="FEE_REMINDER">Fee Notice</option>
              </select>
            </div>
            <div>
              <label className="block font-semibold mb-1">Target Audience</label>
              <select
                aria-label="Announcement audience"
                value={audienceScope}
                onChange={(e) => setAudienceScope(e.target.value as AnnouncementScope)}
                className="w-full rounded border border-slate-300 px-2.5 py-1.5"
              >
                <option value="CENTRE_WIDE">All Students</option>
                <option value="BATCH">Selected Batch</option>
                <option value="CUSTOM_STUDENTS">Selected Students</option>
              </select>
            </div>
          </div>

          {audienceScope === 'BATCH' && (
            <div>
              <label className="block font-semibold mb-1">Target Batch</label>
              <select
                value={batchId}
                onChange={(e) => setBatchId(e.target.value)}
                className="w-full rounded border border-slate-300 px-2.5 py-1.5"
              >
                {batches.map((b) => (
                  <option key={b.id} value={b.id}>{b.name} ({b.grade})</option>
                ))}
              </select>
            </div>
          )}

          <div>
            <label className="block font-semibold mb-1">Title *</label>
            <input
              type="text"
              required
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              placeholder="e.g., Holiday Notice for Pongal"
              className="w-full rounded border border-slate-300 px-3 py-2"
            />
          </div>

          <div>
            <label className="block font-semibold mb-1">Message *</label>
            <textarea
              rows={3}
              required
              value={body}
              onChange={(e) => setBody(e.target.value)}
              placeholder="Write the notice details clearly..."
              className="w-full rounded border border-slate-300 px-3 py-2"
            />
          </div>

          <div className="flex flex-wrap items-center gap-3">
            <label className="inline-flex items-center gap-1.5 font-semibold">
              <input type="checkbox" checked={sendNow} onChange={(e) => setSendNow(e.target.checked)} />
              Send immediately
            </label>
            {!sendNow && (
              <input
                type="datetime-local"
                value={scheduledFor}
                onChange={(e) => setScheduledFor(e.target.value)}
                className="rounded border border-slate-300 px-2 py-1 font-mono"
              />
            )}
          </div>

          <Button type="submit" variant="primary" size="sm" loading={busy} leftIcon={<Send className="h-3.5 w-3.5" />}>
            {sendNow ? 'Broadcast Announcement' : 'Schedule Announcement'}
          </Button>
        </form>

        <div className="lg:col-span-7 rounded-xl border border-slate-200 bg-white p-5 space-y-3">
          <h2 className="text-base font-semibold text-slate-900">Announcement History ({announcements.length})</h2>
          {announcements.length === 0 ? (
            <p className="text-xs text-slate-500">No announcements dispatched yet.</p>
          ) : (
            <div className="space-y-2.5">
              {announcements.map((a) => (
                <div key={a.id} className="rounded-lg border border-slate-200 bg-slate-50 p-3.5 space-y-1 text-xs">
                  <div className="flex items-center justify-between gap-2">
                    <span className="font-semibold text-slate-900">{a.title}</span>
                    <div className="flex items-center gap-1.5">
                      <StatusBadge tone="finalized">{a.category}</StatusBadge>
                      <StatusBadge tone={a.status === 'DISPATCHED' ? 'present' : 'late'}>{a.status}</StatusBadge>
                    </div>
                  </div>
                  <p className="text-slate-600">{a.messageBody}</p>
                  <div className="text-[11px] text-slate-500">
                    Scope: {a.audienceScope} • Sent: {a.sentCount}/{a.totalTargeted}
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
