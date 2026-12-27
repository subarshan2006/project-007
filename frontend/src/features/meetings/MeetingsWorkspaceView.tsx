import React, { useCallback, useEffect, useState } from 'react';
import { CalendarClock, Check, Clock, Plus, Send, X } from 'lucide-react';
import { Button } from '../../components/ui/Button';
import { EmptyState } from '../../components/ui/EmptyState';
import { Modal } from '../../components/ui/Modal';
import { StatusBadge } from '../../shared/ui/StatusBadge';
import { type StudentDto, fetchStudents } from '../students/studentsApi';
import {
  type MeetingDto,
  type MeetingSlotDto,
  createMeeting,
  createMeetingSlot,
  fetchMeetingSlots,
  fetchMeetings,
  updateMeeting,
} from './meetingsApi';

export function MeetingsWorkspaceView() {
  const [meetings, setMeetings] = useState<MeetingDto[]>([]);
  const [slots, setSlots] = useState<MeetingSlotDto[]>([]);
  const [students, setStudents] = useState<StudentDto[]>([]);
  const [statusFilter, setStatusFilter] = useState('');
  const [loading, setLoading] = useState(true);
  const [working, setWorking] = useState(false);

  // Schedule modal
  const [modalOpen, setModalOpen] = useState(false);
  const [studentId, setStudentId] = useState('');
  const [scheduledDate, setScheduledDate] = useState(() => new Date().toISOString().slice(0, 10));
  const [startTime, setStartTime] = useState('17:00');
  const [endTime, setEndTime] = useState('17:30');
  const [agenda, setAgenda] = useState('');
  const [privateNotes, setPrivateNotes] = useState('');
  const [sendReminder, setSendReminder] = useState(true);

  // New slot form
  const [slotDay, setSlotDay] = useState('SATURDAY');
  const [slotStart, setSlotStart] = useState('10:00');
  const [slotEnd, setSlotEnd] = useState('12:00');

  const loadData = useCallback(async () => {
    setLoading(true);
    try {
      const [mList, sList, stuPage] = await Promise.all([
        fetchMeetings(statusFilter || undefined),
        fetchMeetingSlots(),
        fetchStudents({ status: 'ACTIVE', page: 0, size: 100 }),
      ]);
      setMeetings(mList);
      setSlots(sList);
      setStudents(stuPage.items);
      if (!studentId && stuPage.items.length > 0) setStudentId(stuPage.items[0].id);
    } finally {
      setLoading(false);
    }
  }, [statusFilter, studentId]);

  useEffect(() => {
    void loadData();
  }, [loadData]);

  const handleCreate = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!studentId) return;
    setWorking(true);
    try {
      await createMeeting({
        studentId,
        requestedBy: 'STAFF',
        scheduledDate,
        startTime,
        endTime,
        agenda: agenda || undefined,
        privateNotes: privateNotes || undefined,
        sendReminder,
      });
      setModalOpen(false);
      setAgenda('');
      setPrivateNotes('');
      await loadData();
    } finally {
      setWorking(false);
    }
  };

  const handleStatusUpdate = async (m: MeetingDto, nextStatus: string, notify: boolean) => {
    setWorking(true);
    try {
      await updateMeeting(m.id, { status: nextStatus, sendNotification: notify });
      await loadData();
    } finally {
      setWorking(false);
    }
  };

  const handleAddSlot = async (e: React.FormEvent) => {
    e.preventDefault();
    setWorking(true);
    try {
      await createMeetingSlot({ dayOfWeek: slotDay, startTime: slotStart, endTime: slotEnd });
      await loadData();
    } finally {
      setWorking(false);
    }
  };

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-[#0F172A]">Parent Meetings &amp; Slots</h1>
          <p className="text-sm text-[#64748B]">
            Approve parent requests, reschedule meetings, store private notes, and send WhatsApp reminders.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <select
            aria-label="Filter meetings by status"
            value={statusFilter}
            onChange={(e) => setStatusFilter(e.target.value)}
            className="rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-xs font-medium"
          >
            <option value="">All Statuses</option>
            <option value="REQUESTED">Requested</option>
            <option value="APPROVED">Approved</option>
            <option value="RESCHEDULED">Rescheduled</option>
            <option value="COMPLETED">Completed</option>
            <option value="REJECTED">Rejected</option>
          </select>
          <Button
            variant="primary"
            size="sm"
            leftIcon={<Plus className="h-3.5 w-3.5" />}
            onClick={() => setModalOpen(true)}
          >
            Schedule Meeting
          </Button>
        </div>
      </div>

      <div className="grid gap-5 lg:grid-cols-12">
        <div className="lg:col-span-8 space-y-3">
          {loading ? (
            <div className="rounded-xl border border-slate-200 bg-white p-6 text-xs text-slate-500">
              Loading meetings…
            </div>
          ) : meetings.length === 0 ? (
            <EmptyState
              icon={<CalendarClock className="h-6 w-6 text-slate-400" />}
              title="No parent meetings yet"
              description="Schedule a parent-tutor review or approve incoming requests from WhatsApp."
            />
          ) : (
            meetings.map((m) => (
              <div key={m.id} className="rounded-xl border border-slate-200 bg-white p-4 space-y-2.5">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div>
                    <div className="text-sm font-semibold text-slate-900">
                      {m.studentName} <span className="font-mono text-xs text-slate-500">#{m.admissionNumber}</span>
                    </div>
                    <div className="text-xs text-slate-500 font-mono">
                      {m.scheduledDate} • {m.startTime} – {m.endTime} ({m.requestedBy})
                    </div>
                  </div>
                  <StatusBadge
                    tone={
                      m.status === 'APPROVED' || m.status === 'COMPLETED'
                        ? 'present'
                        : m.status === 'REJECTED'
                          ? 'absent'
                          : 'late'
                    }
                  >
                    {m.status}
                  </StatusBadge>
                </div>

                {m.agenda && <div className="text-xs text-slate-700">Agenda: {m.agenda}</div>}
                {m.privateNotes && (
                  <div className="rounded bg-slate-50 border border-slate-200 px-2.5 py-1.5 text-[11px] text-slate-600">
                    <strong>Private Staff Notes:</strong> {m.privateNotes}
                  </div>
                )}

                <div className="flex flex-wrap gap-2 pt-1">
                  {m.status === 'REQUESTED' && (
                    <>
                      <Button
                        variant="primary"
                        size="sm"
                        disabled={working}
                        leftIcon={<Check className="h-3 w-3" />}
                        onClick={() => void handleStatusUpdate(m, 'APPROVED', true)}
                      >
                        Approve &amp; Notify
                      </Button>
                      <Button
                        variant="secondary"
                        size="sm"
                        disabled={working}
                        leftIcon={<X className="h-3 w-3" />}
                        onClick={() => void handleStatusUpdate(m, 'REJECTED', true)}
                      >
                        Decline
                      </Button>
                    </>
                  )}
                  <Button
                    variant="secondary"
                    size="sm"
                    disabled={working}
                    leftIcon={<Send className="h-3 w-3" />}
                    onClick={() => void handleStatusUpdate(m, m.status === 'REQUESTED' ? 'APPROVED' : m.status, true)}
                  >
                    Send Reminder
                  </Button>
                </div>
              </div>
            ))
          )}
        </div>

        {/* Available Staff Slots */}
        <div className="lg:col-span-4 rounded-xl border border-slate-200 bg-white p-4 space-y-4">
          <div className="flex items-center gap-2 text-sm font-semibold text-slate-900">
            <Clock className="h-4 w-4 text-indigo-600" />
            Available Staff Meeting Slots
          </div>

          <form onSubmit={handleAddSlot} className="space-y-2 text-xs">
            <select
              value={slotDay}
              onChange={(e) => setSlotDay(e.target.value)}
              className="w-full rounded border border-slate-300 px-2.5 py-1.5"
            >
              {['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY'].map((d) => (
                <option key={d} value={d}>{d}</option>
              ))}
            </select>
            <div className="grid grid-cols-2 gap-2">
              <input
                type="time"
                value={slotStart}
                onChange={(e) => setSlotStart(e.target.value)}
                className="rounded border border-slate-300 px-2 py-1 font-mono"
              />
              <input
                type="time"
                value={slotEnd}
                onChange={(e) => setSlotEnd(e.target.value)}
                className="rounded border border-slate-300 px-2 py-1 font-mono"
              />
            </div>
            <Button type="submit" variant="secondary" size="sm" disabled={working}>
              Add Available Slot
            </Button>
          </form>

          <div className="space-y-1.5 text-xs">
            {slots.map((s) => (
              <div key={s.id} className="flex items-center justify-between rounded bg-slate-50 px-3 py-2 border border-slate-200">
                <span className="font-semibold">{s.dayOfWeek}</span>
                <span className="font-mono text-slate-600">{s.startTime} – {s.endTime}</span>
              </div>
            ))}
          </div>
        </div>
      </div>

      <Modal open={modalOpen} onClose={() => setModalOpen(false)} title="Schedule Parent Meeting">
        <form onSubmit={handleCreate} className="space-y-3 text-xs">
          <div>
            <label className="block font-semibold mb-1">Student *</label>
            <select
              required
              value={studentId}
              onChange={(e) => setStudentId(e.target.value)}
              className="w-full rounded border border-slate-300 px-3 py-2"
            >
              {students.map((s) => (
                <option key={s.id} value={s.id}>
                  {s.fullName} (#{s.admissionNumber})
                </option>
              ))}
            </select>
          </div>
          <div className="grid grid-cols-3 gap-2">
            <div>
              <label className="block font-semibold mb-1">Date *</label>
              <input
                type="date"
                required
                value={scheduledDate}
                onChange={(e) => setScheduledDate(e.target.value)}
                className="w-full rounded border border-slate-300 px-2 py-1.5 font-mono"
              />
            </div>
            <div>
              <label className="block font-semibold mb-1">Start *</label>
              <input
                type="time"
                required
                value={startTime}
                onChange={(e) => setStartTime(e.target.value)}
                className="w-full rounded border border-slate-300 px-2 py-1.5 font-mono"
              />
            </div>
            <div>
              <label className="block font-semibold mb-1">End</label>
              <input
                type="time"
                value={endTime}
                onChange={(e) => setEndTime(e.target.value)}
                className="w-full rounded border border-slate-300 px-2 py-1.5 font-mono"
              />
            </div>
          </div>
          <div>
            <label className="block font-semibold mb-1">Agenda</label>
            <input
              type="text"
              value={agenda}
              onChange={(e) => setAgenda(e.target.value)}
              placeholder="Monthly progress & exam prep review"
              className="w-full rounded border border-slate-300 px-3 py-2"
            />
          </div>
          <div>
            <label className="block font-semibold mb-1">Private Staff Notes (not sent to parent)</label>
            <textarea
              rows={2}
              value={privateNotes}
              onChange={(e) => setPrivateNotes(e.target.value)}
              className="w-full rounded border border-slate-300 px-3 py-2"
            />
          </div>
          <label className="inline-flex items-center gap-2">
            <input type="checkbox" checked={sendReminder} onChange={(e) => setSendReminder(e.target.checked)} />
            Send WhatsApp meeting confirmation immediately
          </label>
          <div className="flex justify-end gap-2 pt-2">
            <Button variant="secondary" size="sm" onClick={() => setModalOpen(false)}>Cancel</Button>
            <Button type="submit" variant="primary" size="sm" loading={working}>Confirm Meeting</Button>
          </div>
        </form>
      </Modal>
    </div>
  );
}
