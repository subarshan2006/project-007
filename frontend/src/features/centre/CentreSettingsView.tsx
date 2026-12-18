import React, { useCallback, useEffect, useState } from 'react';
import {
  AlertTriangle,
  CheckCircle2,
  History,
  Laptop,
  LogOut,
  Save,
  ShieldAlert,
  Users,
} from 'lucide-react';
import { ApiError } from '../../shared/api/apiClient';
import {
  type ActiveSessionView,
  type AuditLogView,
  type CentreMemberDto,
  fetchCentreAuditLogs,
  fetchCentreMembers,
  listActiveSessions,
  revokeActiveSession,
  updateCurrentCentre,
} from '../../shared/auth/authApi';
import { useAuth } from '../../shared/auth/AuthContext';
import { StatusBadge } from '../../shared/ui/StatusBadge';
import {
  type WhatsAppSessionDto,
  fetchWhatsAppSessionStatus,
} from '../notifications/notificationsApi';

export function CentreSettingsView() {
  const { centre, updateCentreState, signOutAll } = useAuth();

  const [name, setName] = useState(centre?.name ?? '');
  const [ownerName, setOwnerName] = useState(centre?.ownerName ?? '');
  const [contactEmail, setContactEmail] = useState(centre?.contactEmail ?? '');
  const [phone, setPhone] = useState(centre?.phone ?? '');
  const [address, setAddress] = useState(centre?.address ?? '');
  const [timezone, setTimezone] = useState(centre?.timezone ?? 'Asia/Kolkata');
  const [currencyCode, setCurrencyCode] = useState(centre?.currencyCode ?? 'INR');
  const [attendanceLatePolicy, setAttendanceLatePolicy] = useState(
    centre?.attendanceLatePolicy ?? 'COUNT_AS_PRESENT'
  );
  const [attendanceLeavePolicy, setAttendanceLeavePolicy] = useState(
    centre?.attendanceLeavePolicy ?? 'EXCLUDE_FROM_ABSENCE'
  );
  const [whatsappEnabled, setWhatsappEnabled] = useState(centre?.whatsappEnabled ?? false);

  const [saving, setSaving] = useState(false);
  const [feedback, setFeedback] = useState<{ tone: 'present' | 'absent'; text: string } | null>(null);

  const [sessions, setSessions] = useState<ActiveSessionView[]>([]);
  const [members, setMembers] = useState<CentreMemberDto[]>([]);
  const [auditLogs, setAuditLogs] = useState<AuditLogView[]>([]);
  const [auditPage, setAuditPage] = useState(0);
  const [hasNextAudit, setHasNextAudit] = useState(false);
  const [hasPrevAudit, setHasPrevAudit] = useState(false);
  const [loadingMeta, setLoadingMeta] = useState(true);
  const [waSession, setWaSession] = useState<WhatsAppSessionDto | null>(null);

  const loadOperationalData = useCallback(async (page: number) => {
    setLoadingMeta(true);
    try {
      const [sessionList, memberList, auditPageRes, waStatus] = await Promise.all([
        listActiveSessions(),
        fetchCentreMembers(),
        fetchCentreAuditLogs(page, 10),
        fetchWhatsAppSessionStatus().catch(() => null),
      ]);
      setSessions(sessionList);
      setMembers(memberList);
      setAuditLogs(auditPageRes.items);
      setHasNextAudit(auditPageRes.hasNext);
      setHasPrevAudit(auditPageRes.hasPrevious);
      if (waStatus) {
        setWaSession(waStatus);
      }
    } catch (err) {
      setFeedback({
        tone: 'absent',
        text: err instanceof Error ? err.message : 'Unable to load centre settings details.',
      });
    } finally {
      setLoadingMeta(false);
    }
  }, []);

  useEffect(() => {
    void loadOperationalData(auditPage);
  }, [auditPage, loadOperationalData]);

  useEffect(() => {
    if (centre) {
      setName(centre.name);
      setOwnerName(centre.ownerName);
      setContactEmail(centre.contactEmail);
      setPhone(centre.phone);
      setAddress(centre.address);
      setTimezone(centre.timezone);
      setCurrencyCode(centre.currencyCode);
      setAttendanceLatePolicy(centre.attendanceLatePolicy);
      setAttendanceLeavePolicy(centre.attendanceLeavePolicy ?? 'EXCLUDE_FROM_ABSENCE');
      setWhatsappEnabled(centre.whatsappEnabled);
    }
  }, [centre]);

  const handleSaveCentre = async (e: React.FormEvent) => {
    e.preventDefault();
    setSaving(true);
    setFeedback(null);
    try {
      const updated = await updateCurrentCentre({
        name,
        ownerName,
        contactEmail,
        phone,
        address,
        timezone,
        currencyCode,
        attendanceLatePolicy,
        attendanceLeavePolicy,
        whatsappEnabled,
      });
      updateCentreState(updated);
      setFeedback({ tone: 'present', text: 'Centre profile and settings saved.' });
      await loadOperationalData(auditPage);
    } catch (err) {
      setFeedback({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Failed to update centre profile.',
      });
    } finally {
      setSaving(false);
    }
  };

  const handleRevokeSession = async (sessionId: string) => {
    setFeedback(null);
    try {
      await revokeActiveSession(sessionId);
      setSessions((prev) => prev.filter((s) => s.id !== sessionId));
      setFeedback({ tone: 'present', text: 'Session revoked immediately.' });
      await loadOperationalData(auditPage);
    } catch (err) {
      setFeedback({
        tone: 'absent',
        text: err instanceof Error ? err.message : 'Could not revoke session.',
      });
    }
  };

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-[var(--tf-navy-900)]">Centre Settings & Security</h1>
          <p className="text-sm text-[var(--tf-text-secondary)]">
            Manage centre profile, active sessions, workspace members, and login audit trail.
          </p>
        </div>
      </div>

      {feedback && (
        <div
          role="alert"
          className={`flex items-start gap-2 rounded-lg border p-3 text-sm ${
            feedback.tone === 'present'
              ? 'border-[#86EFAC] bg-[#DCFCE7] text-[#166534]'
              : 'border-[#FCA5A5] bg-[#FEE2E2] text-[#991B1B]'
          }`}
        >
          {feedback.tone === 'present' ? (
            <CheckCircle2 className="h-4 w-4 shrink-0 mt-0.5" aria-hidden="true" />
          ) : (
            <AlertTriangle className="h-4 w-4 shrink-0 mt-0.5" aria-hidden="true" />
          )}
          <span>{feedback.text}</span>
        </div>
      )}

      {/* Centre Profile Form */}
      <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-6">
        <h2 className="text-base font-semibold text-[var(--tf-navy-800)]">Tuition Centre Profile</h2>
        <form onSubmit={handleSaveCentre} className="mt-4 grid gap-4 sm:grid-cols-2">
          <div>
            <label htmlFor="centre-name" className="block text-xs font-semibold text-[var(--tf-text-primary)]">
              Centre Name
            </label>
            <input
              id="centre-name"
              type="text"
              required
              value={name}
              onChange={(e) => setName(e.target.value)}
              className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm"
            />
          </div>
          <div>
            <label htmlFor="centre-owner" className="block text-xs font-semibold text-[var(--tf-text-primary)]">
              Owner Name
            </label>
            <input
              id="centre-owner"
              type="text"
              required
              value={ownerName}
              onChange={(e) => setOwnerName(e.target.value)}
              className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm"
            />
          </div>
          <div>
            <label htmlFor="centre-email" className="block text-xs font-semibold text-[var(--tf-text-primary)]">
              Contact Email
            </label>
            <input
              id="centre-email"
              type="email"
              required
              value={contactEmail}
              onChange={(e) => setContactEmail(e.target.value)}
              className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm"
            />
          </div>
          <div>
            <label htmlFor="centre-phone" className="block text-xs font-semibold text-[var(--tf-text-primary)]">
              Phone
            </label>
            <input
              id="centre-phone"
              type="tel"
              required
              value={phone}
              onChange={(e) => setPhone(e.target.value)}
              className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm"
            />
          </div>
          <div className="sm:col-span-2">
            <label htmlFor="centre-address" className="block text-xs font-semibold text-[var(--tf-text-primary)]">
              Address
            </label>
            <input
              id="centre-address"
              type="text"
              required
              value={address}
              onChange={(e) => setAddress(e.target.value)}
              className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm"
            />
          </div>
          <div>
            <label htmlFor="centre-timezone" className="block text-xs font-semibold text-[var(--tf-text-primary)]">
              IANA Timezone
            </label>
            <input
              id="centre-timezone"
              type="text"
              required
              value={timezone}
              onChange={(e) => setTimezone(e.target.value)}
              className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 font-mono text-sm"
            />
          </div>
          <div>
            <label htmlFor="centre-currency" className="block text-xs font-semibold text-[var(--tf-text-primary)]">
              Currency Code
            </label>
            <input
              id="centre-currency"
              type="text"
              required
              maxLength={3}
              value={currencyCode}
              onChange={(e) => setCurrencyCode(e.target.value.toUpperCase())}
              className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 font-mono text-sm"
            />
          </div>
          <div>
            <label htmlFor="centre-late-policy" className="block text-xs font-semibold text-[var(--tf-text-primary)]">
              Attendance Late Policy
            </label>
            <select
              id="centre-late-policy"
              value={attendanceLatePolicy}
              onChange={(e) => setAttendanceLatePolicy(e.target.value)}
              className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm"
            >
              <option value="COUNT_AS_PRESENT">Count Late as Present (100%)</option>
              <option value="HALF_DAY">Count Late as Half-Day (50%)</option>
              <option value="COUNT_AS_ABSENT">Count Late as Absent (0%)</option>
            </select>
          </div>
          <div>
            <label htmlFor="centre-leave-policy" className="block text-xs font-semibold text-[var(--tf-text-primary)]">
              Attendance Leave Policy
            </label>
            <select
              id="centre-leave-policy"
              value={attendanceLeavePolicy}
              onChange={(e) => setAttendanceLeavePolicy(e.target.value)}
              className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm"
            >
              <option value="EXCLUDE_FROM_ABSENCE">Exclude Approved Leave from %</option>
              <option value="COUNT_AS_ABSENT">Include Leave in Total Sessions (0%)</option>
            </select>
          </div>

          <div className="sm:col-span-2 rounded-lg border border-[var(--tf-border-subtle)] bg-[var(--tf-bg-subtle)] p-3.5 space-y-2">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <label
                htmlFor="centre-whatsapp-enabled"
                className="flex items-start gap-2.5 text-sm font-medium text-[var(--tf-navy-900)] cursor-pointer"
              >
                <input
                  id="centre-whatsapp-enabled"
                  type="checkbox"
                  checked={whatsappEnabled}
                  onChange={(e) => setWhatsappEnabled(e.target.checked)}
                  className="mt-0.5 h-4 w-4 rounded border-[var(--tf-border-input)]"
                />
                <span>
                  Enable WhatsApp Automated Notifications
                  <span className="block text-xs font-normal text-[var(--tf-text-secondary)]">
                    Automatically queue and dispatch WhatsApp alerts to opted-in guardians via your connected QR WhatsApp number or Cloud API.
                  </span>
                </span>
              </label>
              {waSession && (
                <StatusBadge tone={waSession.status === 'CONNECTED' ? 'present' : 'neutral'}>
                  {waSession.status === 'CONNECTED'
                    ? `QR Linked: ${waSession.phoneNumber ?? 'Connected'}`
                    : 'QR Not Linked (Connect in WhatsApp Logs)'}
                </StatusBadge>
              )}
            </div>
          </div>

          <div className="sm:col-span-2 flex justify-end">
            <button
              type="submit"
              disabled={saving}
              className="inline-flex items-center gap-2 rounded-lg bg-[var(--tf-mode-primary)] px-4 py-2 text-sm font-semibold text-white hover:bg-[var(--tf-mode-primary-hover)] disabled:opacity-60"
            >
              <Save className="h-4 w-4" aria-hidden="true" />
              {saving ? 'Saving…' : 'Save Centre Settings'}
            </button>
          </div>
        </form>
      </section>

      <div className="grid gap-6 lg:grid-cols-2">
        {/* Active Sessions */}
        <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5">
          <div className="flex items-center justify-between gap-2">
            <h2 className="flex items-center gap-2 text-base font-semibold text-[var(--tf-navy-800)]">
              <Laptop className="h-4 w-4 text-[var(--tf-blue-600)]" aria-hidden="true" />
              Active Sessions ({sessions.length})
            </h2>
            <button
              type="button"
              onClick={() => void signOutAll()}
              className="inline-flex items-center gap-1.5 rounded-lg border border-[#FCA5A5] bg-[#FEE2E2] px-3 py-1.5 text-xs font-semibold text-[#991B1B] hover:bg-red-200"
            >
              <LogOut className="h-3.5 w-3.5" aria-hidden="true" />
              Sign Out All Devices
            </button>
          </div>

          <div className="mt-4 space-y-2.5">
            {sessions.map((s) => (
              <div
                key={s.id}
                className="flex items-center justify-between gap-3 rounded-lg border border-[var(--tf-border-subtle)] bg-[var(--tf-bg-canvas)] p-3 text-xs"
              >
                <div className="min-w-0">
                  <div className="flex items-center gap-2">
                    <span className="font-mono font-semibold text-[var(--tf-text-primary)]">
                      {s.ipAddress || 'unknown IP'}
                    </span>
                    {s.current && <StatusBadge tone="finalized">Current</StatusBadge>}
                  </div>
                  <p className="mt-1 truncate text-[var(--tf-text-secondary)]">
                    {s.userAgent || 'API / Browser Session'}
                  </p>
                </div>
                {!s.current && (
                  <button
                    type="button"
                    onClick={() => void handleRevokeSession(s.id)}
                    className="shrink-0 rounded-md border border-[var(--tf-border-input)] bg-white px-2.5 py-1 text-xs font-semibold text-[#991B1B] hover:bg-[#FEE2E2]"
                  >
                    Revoke
                  </button>
                )}
              </div>
            ))}
            {!loadingMeta && sessions.length === 0 && (
              <p className="text-xs text-[var(--tf-text-muted)]">No active sessions found.</p>
            )}
          </div>
        </section>

        {/* Workspace Members */}
        <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5">
          <div className="flex items-center justify-between gap-2">
            <h2 className="flex items-center gap-2 text-base font-semibold text-[var(--tf-navy-800)]">
              <Users className="h-4 w-4 text-[var(--tf-blue-600)]" aria-hidden="true" />
              Workspace Members ({members.length})
            </h2>
            <StatusBadge tone="finalized">
              <ShieldAlert className="h-3.5 w-3.5" aria-hidden="true" />
              Last-Admin Protected
            </StatusBadge>
          </div>

          <div className="mt-4 space-y-2.5">
            {members.map((m) => (
              <div
                key={m.userId}
                className="flex items-center justify-between gap-3 rounded-lg border border-[var(--tf-border-subtle)] bg-[var(--tf-bg-canvas)] p-3 text-xs"
              >
                <div>
                  <div className="font-semibold text-[var(--tf-text-primary)]">
                    {m.fullName} {m.owner ? '• Owner' : ''}
                  </div>
                  <div className="text-[var(--tf-text-secondary)]">{m.email}</div>
                </div>
                <div className="flex items-center gap-2">
                  <StatusBadge tone={m.userStatus === 'ACTIVE' ? 'present' : 'absent'}>
                    {m.userStatus}
                  </StatusBadge>
                </div>
              </div>
            ))}
          </div>
        </section>
      </div>

      {/* Audit Log */}
      <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5">
        <div className="flex items-center justify-between gap-2">
          <h2 className="flex items-center gap-2 text-base font-semibold text-[var(--tf-navy-800)]">
            <History className="h-4 w-4 text-[var(--tf-blue-600)]" aria-hidden="true" />
            Security & Login Audit Trail
          </h2>
          <div className="flex items-center gap-2">
            <button
              type="button"
              disabled={!hasPrevAudit}
              onClick={() => setAuditPage((p) => Math.max(0, p - 1))}
              className="rounded border border-[var(--tf-border-input)] px-2.5 py-1 text-xs font-semibold disabled:opacity-40"
            >
              Previous
            </button>
            <button
              type="button"
              disabled={!hasNextAudit}
              onClick={() => setAuditPage((p) => p + 1)}
              className="rounded border border-[var(--tf-border-input)] px-2.5 py-1 text-xs font-semibold disabled:opacity-40"
            >
              Next
            </button>
          </div>
        </div>

        <div className="mt-4 overflow-x-auto">
          <table className="w-full text-left text-xs">
            <thead className="bg-[var(--tf-bg-subtle)] text-[var(--tf-text-secondary)]">
              <tr>
                <th className="px-3 py-2 font-semibold">Event</th>
                <th className="px-3 py-2 font-semibold">Entity</th>
                <th className="px-3 py-2 font-semibold">Correlation ID</th>
                <th className="px-3 py-2 font-semibold">UTC Timestamp</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[var(--tf-border-subtle)]">
              {auditLogs.map((entry) => (
                <tr key={entry.id}>
                  <td className="px-3 py-2 font-mono font-semibold text-[var(--tf-navy-800)]">
                    {entry.action}
                  </td>
                  <td className="px-3 py-2 text-[var(--tf-text-secondary)]">{entry.entityType}</td>
                  <td className="px-3 py-2 font-mono text-[var(--tf-text-muted)]">
                    {entry.correlationId || '—'}
                  </td>
                  <td className="px-3 py-2 font-mono text-[var(--tf-text-secondary)]">
                    {entry.createdAt}
                  </td>
                </tr>
              ))}
              {!loadingMeta && auditLogs.length === 0 && (
                <tr>
                  <td colSpan={4} className="px-3 py-4 text-center text-[var(--tf-text-muted)]">
                    No audit events recorded yet.
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      </section>
    </div>
  );
}
