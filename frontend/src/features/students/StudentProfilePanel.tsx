import React, { useCallback, useEffect, useState } from 'react';
import {
  AlertTriangle,
  Archive,
  ArrowLeft,
  BookOpen,
  CalendarDays,
  CheckCircle2,
  ClipboardList,
  Download,
  FileText,
  Link2,
  MessageSquare,
  Phone,
  RotateCcw,
  Save,
  Trash2,
  UserMinus,
  Users,
  Wallet,
} from 'lucide-react';
import { ApiError } from '../../shared/api/apiClient';
import { StatusBadge } from '../../shared/ui/StatusBadge';
import { MonthlyReportsPanel } from '../reports/MonthlyReportsPanel';
import { downloadDirectReport } from '../reports/reportsApi';
import {
  type GuardianConsentStatus,
  type GuardianDto,
  type GuardianRelationship,
  type LinkedGuardianSummary,
  type StudentProfileResponse,
  archiveStudent,
  createGuardian,
  deactivateStudent,
  fetchGuardians,
  fetchStudentProfile,
  linkGuardianToStudent,
  rejoinStudent,
  unlinkGuardianFromStudent,
  updateGuardian,
  updateStudent,
  updateStudentGuardianLink,
} from './studentsApi';

type ProfileTab =
  | 'overview'
  | 'attendance'
  | 'daily-study'
  | 'homework'
  | 'academics'
  | 'fees'
  | 'monthly-reports'
  | 'communications';

const RELATIONSHIPS: GuardianRelationship[] = [
  'MOTHER',
  'FATHER',
  'LEGAL_GUARDIAN',
  'GRANDPARENT',
  'SIBLING',
  'RELATIVE',
  'OTHER',
];

function statusTone(status: string) {
  if (status === 'ACTIVE') return 'present';
  if (status === 'INACTIVE') return 'late';
  return 'neutral';
}

function consentTone(status: GuardianConsentStatus) {
  if (status === 'OPTED_IN') return 'present';
  if (status === 'WITHDRAWN') return 'absent';
  return 'neutral';
}

export function StudentProfilePanel({
  studentId,
  onBack,
  onChanged,
}: {
  studentId: string;
  onBack: () => void;
  onChanged: () => void;
}) {
  const [profile, setProfile] = useState<StudentProfileResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [activeTab, setActiveTab] = useState<ProfileTab>('overview');
  const [banner, setBanner] = useState<{ tone: 'present' | 'absent'; text: string } | null>(null);

  // Edit student state
  const [editingStudent, setEditingStudent] = useState(false);
  const [editName, setEditName] = useState('');
  const [editAdm, setEditAdm] = useState('');
  const [editSchool, setEditSchool] = useState('');
  const [editGrade, setEditGrade] = useState('');
  const [editSubjects, setEditSubjects] = useState('');
  const [editJoiningDate, setEditJoiningDate] = useState('');
  const [editDob, setEditDob] = useState('');
  const [editNotes, setEditNotes] = useState('');
  const [editMonthlyFee, setEditMonthlyFee] = useState('');
  const [editFeeDueDay, setEditFeeDueDay] = useState('5');
  const [editAutoFee, setEditAutoFee] = useState(true);

  // Lifecycle reason
  const [lifecycleReason, setLifecycleReason] = useState('');

  // Link guardian state
  const [allGuardians, setAllGuardians] = useState<GuardianDto[]>([]);
  const [linkMode, setLinkMode] = useState<'none' | 'existing' | 'new'>('none');
  const [selectedGuardianId, setSelectedGuardianId] = useState('');
  const [linkRelationship, setLinkRelationship] = useState<GuardianRelationship>('MOTHER');
  const [linkPrimary, setLinkPrimary] = useState(true);
  const [newGName, setNewGName] = useState('');
  const [newGPhone, setNewGPhone] = useState('');
  const [newGSecondary, setNewGSecondary] = useState('');
  const [newGWhatsapp, setNewGWhatsapp] = useState(true);
  const [newGConsent, setNewGConsent] = useState<GuardianConsentStatus>('OPTED_IN');
  const [newGConsentSource, setNewGConsentSource] = useState('ADMISSION_FORM');
  const [newGLanguage, setNewGLanguage] = useState<'en' | 'ta'>('en');

  const loadProfile = useCallback(async () => {
    setLoading(true);
    try {
      const [data, guardianPage] = await Promise.all([
        fetchStudentProfile(studentId),
        fetchGuardians({ page: 0, size: 100 }),
      ]);
      setProfile(data);
      setAllGuardians(guardianPage.items);
      const s = data.student;
      setEditName(s.fullName);
      setEditAdm(s.admissionNumber);
      setEditSchool(s.schoolName ?? '');
      setEditGrade(s.grade);
      setEditSubjects(s.subjects.join(', '));
      setEditJoiningDate(s.joiningDate);
      setEditDob(s.dateOfBirth ?? '');
      setEditNotes(s.notes ?? '');
      setEditMonthlyFee(s.monthlyFeeAmount != null ? String(s.monthlyFeeAmount) : '');
      setEditFeeDueDay(s.feeDueDay != null ? String(s.feeDueDay) : '5');
      setEditAutoFee(s.autoGenerateFee);
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof Error ? err.message : 'Unable to load student profile.',
      });
    } finally {
      setLoading(false);
    }
  }, [studentId]);

  useEffect(() => {
    void loadProfile();
  }, [loadProfile]);

  const handleSaveStudent = async (e: React.FormEvent) => {
    e.preventDefault();
    setBanner(null);
    try {
      await updateStudent(studentId, {
        fullName: editName,
        admissionNumber: editAdm,
        schoolName: editSchool,
        grade: editGrade,
        subjects: editSubjects
          .split(',')
          .map((s) => s.trim())
          .filter(Boolean),
        joiningDate: editJoiningDate,
        dateOfBirth: editDob || undefined,
        notes: editNotes,
        monthlyFeeAmount: editMonthlyFee.trim() ? Number.parseFloat(editMonthlyFee) : undefined,
        feeDueDay: editFeeDueDay.trim() ? Number.parseInt(editFeeDueDay, 10) : undefined,
        autoGenerateFee: editAutoFee,
      });
      setEditingStudent(false);
      setBanner({ tone: 'present', text: 'Student record updated.' });
      await loadProfile();
      onChanged();
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Failed to update student.',
      });
    }
  };

  const handleLifecycleAction = async (action: 'deactivate' | 'archive' | 'rejoin') => {
    setBanner(null);
    try {
      if (action === 'deactivate') {
        await deactivateStudent(studentId, lifecycleReason);
        setBanner({ tone: 'present', text: 'Student marked inactive. All records preserved.' });
      } else if (action === 'archive') {
        await archiveStudent(studentId, lifecycleReason);
        setBanner({
          tone: 'present',
          text: 'Student archived. Attendance, fee, and guardian history preserved.',
        });
      } else {
        await rejoinStudent(studentId, undefined, lifecycleReason);
        setBanner({ tone: 'present', text: 'Student rejoined and restored to active status.' });
      }
      setLifecycleReason('');
      await loadProfile();
      onChanged();
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Lifecycle transition failed.',
      });
    }
  };

  const handleAttachGuardian = async (e: React.FormEvent) => {
    e.preventDefault();
    setBanner(null);
    try {
      let targetGuardianId = selectedGuardianId;
      if (linkMode === 'new') {
        const created = await createGuardian({
          fullName: newGName,
          primaryPhone: newGPhone,
          secondaryPhone: newGSecondary || undefined,
          whatsappEnabled: newGWhatsapp,
          consentStatus: newGConsent,
          consentSource: newGConsentSource,
          preferredLanguage: newGLanguage,
        });
        targetGuardianId = created.id;
      }
      if (!targetGuardianId) {
        setBanner({ tone: 'absent', text: 'Select or create a guardian first.' });
        return;
      }
      await linkGuardianToStudent(studentId, {
        guardianId: targetGuardianId,
        relationship: linkRelationship,
        primaryContact: linkPrimary,
        receivesNotifications: true,
      });
      setLinkMode('none');
      setNewGName('');
      setNewGPhone('');
      setNewGSecondary('');
      setNewGLanguage('en');
      setBanner({ tone: 'present', text: 'Guardian linked to student.' });
      await loadProfile();
      onChanged();
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Could not link guardian.',
      });
    }
  };

  const handleMakePrimary = async (g: LinkedGuardianSummary) => {
    setBanner(null);
    try {
      await updateStudentGuardianLink(studentId, g.guardianId, { primaryContact: true });
      setBanner({ tone: 'present', text: `${g.fullName} set as primary guardian contact.` });
      await loadProfile();
      onChanged();
    } catch (err) {
      setBanner({ tone: 'absent', text: err instanceof Error ? err.message : 'Failed to update link.' });
    }
  };

  const handleToggleConsent = async (g: LinkedGuardianSummary) => {
    setBanner(null);
    const nextStatus: GuardianConsentStatus =
      g.consentStatus === 'OPTED_IN' ? 'WITHDRAWN' : 'OPTED_IN';
    try {
      await updateGuardian(g.guardianId, {
        consentStatus: nextStatus,
        consentSource: nextStatus === 'WITHDRAWN' ? 'GUARDIAN_OPT_OUT' : 'ADMIN_UPDATE',
      });
      setBanner({
        tone: 'present',
        text: `Consent updated to ${nextStatus} for ${g.fullName}.`,
      });
      await loadProfile();
      onChanged();
    } catch (err) {
      setBanner({ tone: 'absent', text: err instanceof Error ? err.message : 'Failed to update consent.' });
    }
  };

  const handleToggleLanguage = async (g: LinkedGuardianSummary) => {
    setBanner(null);
    const nextLang = g.preferredLanguage === 'ta' ? 'en' : 'ta';
    try {
      await updateGuardian(g.guardianId, { preferredLanguage: nextLang });
      setBanner({
        tone: 'present',
        text: `Message language updated to ${nextLang === 'ta' ? 'Tamil (தமிழ்)' : 'English'} for ${g.fullName}.`,
      });
      await loadProfile();
      onChanged();
    } catch (err) {
      setBanner({ tone: 'absent', text: err instanceof Error ? err.message : 'Failed to update language.' });
    }
  };

  const handleUnlink = async (g: LinkedGuardianSummary) => {
    setBanner(null);
    try {
      await unlinkGuardianFromStudent(studentId, g.guardianId);
      setBanner({ tone: 'present', text: `Unlinked ${g.fullName} from student.` });
      await loadProfile();
      onChanged();
    } catch (err) {
      setBanner({ tone: 'absent', text: err instanceof Error ? err.message : 'Failed to unlink guardian.' });
    }
  };

  if (loading && !profile) {
    return (
      <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-6 text-sm text-[var(--tf-text-secondary)]">
        Loading consolidated student profile…
      </div>
    );
  }

  if (!profile) {
    return (
      <div className="space-y-4">
        <button type="button" onClick={onBack} className="inline-flex items-center gap-1.5 text-sm font-semibold text-[var(--tf-blue-700)]">
          <ArrowLeft className="h-4 w-4" aria-hidden="true" /> Back to Students
        </button>
        {banner && <div className="rounded-lg border border-[#FCA5A5] bg-[#FEE2E2] p-3 text-sm text-[#991B1B]">{banner.text}</div>}
      </div>
    );
  }

  const { student, guardians, lifecycleHistory, batches, attendance, fees, academics, communications } = profile;

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <button
          type="button"
          onClick={onBack}
          className="inline-flex items-center gap-1.5 rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-1.5 text-xs font-semibold text-[var(--tf-text-primary)] hover:bg-[var(--tf-bg-subtle)]"
        >
          <ArrowLeft className="h-3.5 w-3.5" aria-hidden="true" />
          Back to Students
        </button>
      </div>

      {banner && (
        <div
          role="alert"
          className={`flex items-start gap-2 rounded-lg border p-3 text-sm ${
            banner.tone === 'present'
              ? 'border-[#86EFAC] bg-[#DCFCE7] text-[#166534]'
              : 'border-[#FCA5A5] bg-[#FEE2E2] text-[#991B1B]'
          }`}
        >
          {banner.tone === 'present' ? (
            <CheckCircle2 className="h-4 w-4 shrink-0 mt-0.5" aria-hidden="true" />
          ) : (
            <AlertTriangle className="h-4 w-4 shrink-0 mt-0.5" aria-hidden="true" />
          )}
          <span>{banner.text}</span>
        </div>
      )}

      {/* Header Summary Card */}
      <section className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-6">
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div>
            <div className="flex flex-wrap items-center gap-2">
              <StatusBadge tone={statusTone(student.status)}>{student.status}</StatusBadge>
              <StatusBadge tone="finalized">Adm #{student.admissionNumber}</StatusBadge>
              <StatusBadge tone="leave">{student.grade}</StatusBadge>
            </div>
            <h1 className="mt-2 text-2xl font-bold text-[var(--tf-navy-900)]">{student.fullName}</h1>
            <p className="mt-1 text-sm text-[var(--tf-text-secondary)]">
              School: <span className="font-medium text-[var(--tf-text-primary)]">{student.schoolName || '—'}</span> •
              Joined: <span className="font-mono">{student.joiningDate}</span>
              {student.dateOfBirth && (
                <> • DOB: <span className="font-mono">{student.dateOfBirth}</span></>
              )}
              {student.monthlyFeeAmount != null && student.monthlyFeeAmount > 0 && (
                <>
                  {' '}• Monthly Fee:{' '}
                  <span className="font-mono font-semibold text-[#166534]">
                    {student.monthlyFeeAmount.toFixed(2)}
                  </span>{' '}
                  (Due Day {student.feeDueDay ?? 10})
                </>
              )}
            </p>
            {student.subjects.length > 0 && (
              <div className="mt-3 flex flex-wrap gap-1.5">
                {student.subjects.map((subj) => (
                  <span key={subj} className="rounded-md bg-[var(--tf-blue-50)] px-2 py-0.5 text-xs font-medium text-[var(--tf-navy-800)]">
                    {subj}
                  </span>
                ))}
              </div>
            )}
          </div>

          <div className="flex flex-col items-end gap-2">
            <div className="flex flex-wrap gap-2">
              <button
                type="button"
                onClick={() => setEditingStudent((v) => !v)}
                className="rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-1.5 text-xs font-semibold text-[var(--tf-text-primary)] hover:bg-[var(--tf-bg-subtle)]"
              >
                {editingStudent ? 'Cancel Edit' : 'Edit Profile'}
              </button>
              {student.status === 'ACTIVE' && (
                <>
                  <button
                    type="button"
                    onClick={() => void handleLifecycleAction('deactivate')}
                    className="inline-flex items-center gap-1 rounded-lg border border-[#FCD34D] bg-[#FEF3C7] px-3 py-1.5 text-xs font-semibold text-[#92400E]"
                  >
                    <UserMinus className="h-3.5 w-3.5" aria-hidden="true" />
                    Deactivate
                  </button>
                  <button
                    type="button"
                    onClick={() => void handleLifecycleAction('archive')}
                    className="inline-flex items-center gap-1 rounded-lg border border-[#CBD5E1] bg-[#F1F5F9] px-3 py-1.5 text-xs font-semibold text-[#475569]"
                  >
                    <Archive className="h-3.5 w-3.5" aria-hidden="true" />
                    Archive
                  </button>
                </>
              )}
              {student.status === 'INACTIVE' && (
                <>
                  <button
                    type="button"
                    onClick={() => void handleLifecycleAction('archive')}
                    className="inline-flex items-center gap-1 rounded-lg border border-[#CBD5E1] bg-[#F1F5F9] px-3 py-1.5 text-xs font-semibold text-[#475569]"
                  >
                    <Archive className="h-3.5 w-3.5" aria-hidden="true" />
                    Archive
                  </button>
                  <button
                    type="button"
                    onClick={() => void handleLifecycleAction('rejoin')}
                    className="inline-flex items-center gap-1 rounded-lg bg-[var(--tf-blue-600)] px-3 py-1.5 text-xs font-semibold text-white hover:bg-[var(--tf-blue-700)]"
                  >
                    <RotateCcw className="h-3.5 w-3.5" aria-hidden="true" />
                    Rejoin Student
                  </button>
                </>
              )}
              {student.status === 'ARCHIVED' && (
                <button
                  type="button"
                  onClick={() => void handleLifecycleAction('rejoin')}
                  className="inline-flex items-center gap-1 rounded-lg bg-[var(--tf-blue-600)] px-3 py-1.5 text-xs font-semibold text-white hover:bg-[var(--tf-blue-700)]"
                >
                  <RotateCcw className="h-3.5 w-3.5" aria-hidden="true" />
                  Rejoin Student
                </button>
              )}
            </div>
            <input
              type="text"
              value={lifecycleReason}
              onChange={(e) => setLifecycleReason(e.target.value)}
              placeholder="Optional lifecycle reason (for deactivate/archive/rejoin)"
              aria-label="Lifecycle transition reason"
              className="w-72 rounded-lg border border-[var(--tf-border-input)] px-2.5 py-1 text-xs"
            />
          </div>
        </div>

        {editingStudent && (
          <form onSubmit={handleSaveStudent} className="mt-5 border-t border-[var(--tf-border-subtle)] pt-5 grid gap-4 sm:grid-cols-2">
            <div>
              <label htmlFor="edit-s-name" className="block text-xs font-semibold">Full Name</label>
              <input id="edit-s-name" type="text" required value={editName} onChange={(e) => setEditName(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
            </div>
            <div>
              <label htmlFor="edit-s-adm" className="block text-xs font-semibold">Admission Number</label>
              <input id="edit-s-adm" type="text" required value={editAdm} onChange={(e) => setEditAdm(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
            </div>
            <div>
              <label htmlFor="edit-s-school" className="block text-xs font-semibold">School</label>
              <input id="edit-s-school" type="text" value={editSchool} onChange={(e) => setEditSchool(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
            </div>
            <div>
              <label htmlFor="edit-s-grade" className="block text-xs font-semibold">Grade</label>
              <input id="edit-s-grade" type="text" required value={editGrade} onChange={(e) => setEditGrade(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
            </div>
            <div>
              <label htmlFor="edit-s-subjects" className="block text-xs font-semibold">Subjects (comma-separated)</label>
              <input id="edit-s-subjects" type="text" value={editSubjects} onChange={(e) => setEditSubjects(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
            </div>
            <div className="grid grid-cols-2 gap-2">
              <div>
                <label htmlFor="edit-s-join" className="block text-xs font-semibold">Joining Date</label>
                <input id="edit-s-join" type="date" required value={editJoiningDate} onChange={(e) => setEditJoiningDate(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
              </div>
              <div>
                <label htmlFor="edit-s-dob" className="block text-xs font-semibold">DOB (optional)</label>
                <input id="edit-s-dob" type="date" value={editDob} onChange={(e) => setEditDob(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
              </div>
            </div>
            <div>
              <label htmlFor="edit-s-fee" className="block text-xs font-semibold">Monthly Tuition Fee</label>
              <input id="edit-s-fee" type="number" min="0" step="0.01" value={editMonthlyFee} onChange={(e) => setEditMonthlyFee(e.target.value)} placeholder="1500.00" className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 font-mono text-sm" />
            </div>
            <div className="grid grid-cols-2 gap-2">
              <div>
                <label htmlFor="edit-s-due-day" className="block text-xs font-semibold">Fee Due Day (1–28)</label>
                <input id="edit-s-due-day" type="number" min="1" max="28" value={editFeeDueDay} onChange={(e) => setEditFeeDueDay(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 font-mono text-sm" />
              </div>
              <div className="flex items-end pb-2">
                <label className="inline-flex items-center gap-1.5 text-xs font-semibold">
                  <input type="checkbox" checked={editAutoFee} onChange={(e) => setEditAutoFee(e.target.checked)} />
                  Auto Monthly Fee
                </label>
              </div>
            </div>
            <div className="sm:col-span-2 flex justify-end">
              <button type="submit" className="inline-flex items-center gap-1.5 rounded-lg bg-[var(--tf-mode-primary)] px-4 py-2 text-sm font-semibold text-white">
                <Save className="h-4 w-4" aria-hidden="true" />
                Save Changes
              </button>
            </div>
          </form>
        )}
      </section>

      {/* Consolidated Profile Tabs */}
      <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white">
        <div role="tablist" aria-label="Student profile tabs" className="flex flex-wrap gap-1 border-b border-[var(--tf-border-subtle)] p-2">
          {(
            [
              { id: 'overview', label: `Overview & Guardians (${guardians.length})`, icon: Users },
              { id: 'attendance', label: 'Attendance', icon: CheckCircle2 },
              { id: 'daily-study', label: 'Daily Study', icon: ClipboardList },
              { id: 'homework', label: 'Homework', icon: CalendarDays },
              { id: 'academics', label: 'Examination Results', icon: BookOpen },
              { id: 'fees', label: 'Fees & Payments', icon: Wallet },
              { id: 'monthly-reports', label: 'Monthly Reports', icon: FileText },
              { id: 'communications', label: 'Communication History', icon: MessageSquare },
            ] as const
          ).map((t) => {
            const Icon = t.icon;
            const active = activeTab === t.id;
            return (
              <button
                key={t.id}
                type="button"
                role="tab"
                aria-selected={active}
                onClick={() => setActiveTab(t.id)}
                className={`inline-flex items-center gap-1.5 rounded-lg px-3 py-2 text-xs font-semibold transition-colors ${
                  active
                    ? 'bg-[var(--tf-blue-600)] text-white'
                    : 'text-[var(--tf-text-secondary)] hover:bg-[var(--tf-bg-subtle)]'
                }`}
              >
                <Icon className="h-3.5 w-3.5" aria-hidden="true" />
                {t.label}
              </button>
            );
          })}
        </div>

        <div className="p-6">
          {activeTab === 'overview' && (
            <div className="space-y-6">
              <div className="grid gap-3 sm:grid-cols-4 rounded-xl border border-[#E2E8F0] bg-[#F8FAFC] p-4 text-xs">
                <div>
                  <div className="text-[#64748B]">Education Board</div>
                  <div className="mt-0.5 font-semibold text-[#0F172A]">{student.educationBoard || 'Not specified'}</div>
                </div>
                <div>
                  <div className="text-[#64748B]">Preferred Language</div>
                  <div className="mt-0.5 font-semibold text-[#0F172A]">{student.preferredLanguage || 'en'}</div>
                </div>
                <div>
                  <div className="text-[#64748B]">Enrolled Batches</div>
                  <div className="mt-0.5 font-semibold text-[#0F172A]">{batches.items.length}</div>
                </div>
                <div>
                  <div className="text-[#64748B]">Alternative Contact</div>
                  <div className="mt-0.5 font-mono font-semibold text-[#0F172A]">
                    {student.alternativeContactNumber || '—'}
                  </div>
                </div>
              </div>

              {batches.items.length > 0 && (
                <div className="space-y-2">
                  <h3 className="text-sm font-semibold text-[#0F172A]">Enrolled Batches ({batches.items.length})</h3>
                  {batches.items.map((item) => (
                    <div key={`${item.id}-${item.timestamp}`} className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-[var(--tf-border-subtle)] p-3 text-sm">
                      <div>
                        <div className="font-semibold text-[var(--tf-text-primary)]">{item.title}</div>
                        <div className="font-mono text-xs text-[var(--tf-text-secondary)]">{item.timestamp}</div>
                      </div>
                      <StatusBadge tone={item.status === 'ACTIVE' ? 'present' : item.status === 'TRANSFERRED' ? 'late' : 'neutral'}>
                        {item.status}
                      </StatusBadge>
                    </div>
                  ))}
                </div>
              )}

              <div className="space-y-4">
              <div className="flex flex-wrap items-center justify-between gap-3">
                <h2 className="text-base font-semibold text-[var(--tf-navy-800)]">
                  Linked Parents & Guardians
                </h2>
                <div className="flex gap-2">
                  <button
                    type="button"
                    onClick={() => setLinkMode(linkMode === 'existing' ? 'none' : 'existing')}
                    className="inline-flex items-center gap-1.5 rounded-lg border border-[var(--tf-border-input)] px-3 py-1.5 text-xs font-semibold text-[var(--tf-text-primary)] hover:bg-[var(--tf-bg-subtle)]"
                  >
                    <Link2 className="h-3.5 w-3.5" aria-hidden="true" />
                    Link Existing Guardian
                  </button>
                  <button
                    type="button"
                    onClick={() => setLinkMode(linkMode === 'new' ? 'none' : 'new')}
                    className="inline-flex items-center gap-1.5 rounded-lg bg-[var(--tf-mode-primary)] px-3 py-1.5 text-xs font-semibold text-white"
                  >
                    + Add New Guardian
                  </button>
                </div>
              </div>

              {linkMode !== 'none' && (
                <form onSubmit={handleAttachGuardian} className="rounded-lg border border-[var(--tf-border-subtle)] bg-[var(--tf-bg-canvas)] p-4 space-y-3">
                  <div className="grid gap-3 sm:grid-cols-3">
                    {linkMode === 'existing' ? (
                      <div className="sm:col-span-2">
                        <label htmlFor="existing-guardian-select" className="block text-xs font-semibold">Select Existing Guardian</label>
                        <select
                          id="existing-guardian-select"
                          value={selectedGuardianId}
                          onChange={(e) => setSelectedGuardianId(e.target.value)}
                          required
                          className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm"
                        >
                          <option value="">Choose guardian…</option>
                          {allGuardians.map((g) => (
                            <option key={g.id} value={g.id}>
                              {g.fullName} ({g.primaryPhone})
                            </option>
                          ))}
                        </select>
                      </div>
                    ) : (
                      <>
                        <div>
                          <label htmlFor="new-g-name" className="block text-xs font-semibold">Guardian Name *</label>
                          <input id="new-g-name" type="text" required value={newGName} onChange={(e) => setNewGName(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm" />
                        </div>
                        <div>
                          <label htmlFor="new-g-phone" className="block text-xs font-semibold">Primary Phone *</label>
                          <input id="new-g-phone" type="tel" required value={newGPhone} onChange={(e) => setNewGPhone(e.target.value)} placeholder="+91 9876543210" className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm" />
                        </div>
                      </>
                    )}
                    <div>
                      <label htmlFor="link-rel" className="block text-xs font-semibold">Relationship</label>
                      <select id="link-rel" value={linkRelationship} onChange={(e) => setLinkRelationship(e.target.value as GuardianRelationship)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm">
                        {RELATIONSHIPS.map((rel) => (
                          <option key={rel} value={rel}>{rel}</option>
                        ))}
                      </select>
                    </div>
                  </div>

                  {linkMode === 'new' && (
                    <div className="grid gap-3 sm:grid-cols-4">
                      <div>
                        <label htmlFor="new-g-sec" className="block text-xs font-semibold">Secondary Phone</label>
                        <input id="new-g-sec" type="tel" value={newGSecondary} onChange={(e) => setNewGSecondary(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm" />
                      </div>
                      <div>
                        <label htmlFor="new-g-consent" className="block text-xs font-semibold">Consent Status</label>
                        <select id="new-g-consent" value={newGConsent} onChange={(e) => setNewGConsent(e.target.value as GuardianConsentStatus)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm">
                          <option value="OPTED_IN">OPTED_IN</option>
                          <option value="NOT_ASKED">NOT_ASKED</option>
                          <option value="WITHDRAWN">WITHDRAWN</option>
                        </select>
                      </div>
                      <div>
                        <label htmlFor="new-g-lang" className="block text-xs font-semibold">Parent Language</label>
                        <select id="new-g-lang" value={newGLanguage} onChange={(e) => setNewGLanguage(e.target.value as 'en' | 'ta')} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm">
                          <option value="en">English (en)</option>
                          <option value="ta">Tamil — தமிழ் (ta)</option>
                        </select>
                      </div>
                      <div>
                        <label htmlFor="new-g-source" className="block text-xs font-semibold">Consent Source</label>
                        <input id="new-g-source" type="text" value={newGConsentSource} onChange={(e) => setNewGConsentSource(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm" />
                      </div>
                    </div>
                  )}

                  <div className="flex flex-wrap items-center justify-between gap-3">
                    <div className="flex flex-wrap gap-4 text-xs">
                      <label className="inline-flex items-center gap-1.5">
                        <input type="checkbox" checked={linkPrimary} onChange={(e) => setLinkPrimary(e.target.checked)} />
                        Primary Contact
                      </label>
                      {linkMode === 'new' && (
                        <label className="inline-flex items-center gap-1.5">
                          <input type="checkbox" checked={newGWhatsapp} onChange={(e) => setNewGWhatsapp(e.target.checked)} />
                          WhatsApp Enabled
                        </label>
                      )}
                    </div>
                    <button type="submit" className="rounded-lg bg-[var(--tf-blue-600)] px-4 py-1.5 text-xs font-semibold text-white">
                      Save Guardian Link
                    </button>
                  </div>
                </form>
              )}

              <div className="space-y-3">
                {guardians.map((g) => (
                  <div key={g.guardianId} className="rounded-lg border border-[var(--tf-border-subtle)] p-4 flex flex-wrap items-start justify-between gap-4">
                    <div>
                      <div className="flex flex-wrap items-center gap-2">
                        <span className="font-semibold text-[var(--tf-text-primary)]">{g.fullName}</span>
                        <StatusBadge tone="finalized">{g.relationship}</StatusBadge>
                        {g.primaryContact && <StatusBadge tone="present">Primary Contact</StatusBadge>}
                        {g.totalLinkedStudents > 1 && (
                          <StatusBadge tone="leave">Siblings Linked ({g.totalLinkedStudents})</StatusBadge>
                        )}
                      </div>
                      <div className="mt-1.5 flex flex-wrap items-center gap-3 text-xs text-[var(--tf-text-secondary)]">
                        <span className="inline-flex items-center gap-1 font-mono">
                          <Phone className="h-3.5 w-3.5" aria-hidden="true" />
                          {g.primaryPhone}
                        </span>
                        {g.secondaryPhone && <span className="font-mono">Alt: {g.secondaryPhone}</span>}
                        <StatusBadge tone={g.whatsappEnabled ? 'leave' : 'neutral'}>
                          {g.whatsappEnabled ? 'WhatsApp Active' : 'No WhatsApp'}
                        </StatusBadge>
                        <StatusBadge tone={g.preferredLanguage === 'ta' ? 'finalized' : 'neutral'}>
                          {g.preferredLanguage === 'ta' ? 'Language: Tamil (தமிழ்)' : 'Language: English'}
                        </StatusBadge>
                        <StatusBadge tone={consentTone(g.consentStatus)}>
                          Consent: {g.consentStatus}
                        </StatusBadge>
                      </div>
                      {g.consentUpdatedAt && (
                        <p className="mt-1 text-[11px] text-[var(--tf-text-muted)]">
                          Consent recorded {g.consentUpdatedAt} via {g.consentSource || 'ADMIN'}
                        </p>
                      )}
                    </div>

                    <div className="flex flex-wrap gap-2">
                      <button
                        type="button"
                        onClick={() => void handleToggleLanguage(g)}
                        className="rounded-md border border-[var(--tf-border-input)] px-2.5 py-1 text-xs font-semibold text-[var(--tf-text-primary)]"
                      >
                        {g.preferredLanguage === 'ta' ? 'Switch to English' : 'Switch to Tamil'}
                      </button>
                      {!g.primaryContact && (
                        <button
                          type="button"
                          onClick={() => void handleMakePrimary(g)}
                          className="rounded-md border border-[var(--tf-border-input)] px-2.5 py-1 text-xs font-semibold text-[var(--tf-text-primary)]"
                        >
                          Make Primary
                        </button>
                      )}
                      <button
                        type="button"
                        onClick={() => void handleToggleConsent(g)}
                        className="rounded-md border border-[var(--tf-border-input)] px-2.5 py-1 text-xs font-semibold text-[var(--tf-text-primary)]"
                      >
                        {g.consentStatus === 'OPTED_IN' ? 'Withdraw Consent' : 'Mark Opted In'}
                      </button>
                      <button
                        type="button"
                        onClick={() => void handleUnlink(g)}
                        className="inline-flex items-center gap-1 rounded-md border border-[#FCA5A5] bg-[#FEE2E2] px-2.5 py-1 text-xs font-semibold text-[#991B1B]"
                      >
                        <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />
                        Unlink
                      </button>
                    </div>
                  </div>
                ))}
                {guardians.length === 0 && (
                  <p className="text-sm text-[var(--tf-text-muted)]">No guardians linked to this student yet.</p>
                )}
              </div>
              </div>
            </div>
          )}

          {activeTab === 'daily-study' && (
            <div className="space-y-3 text-sm">
              <h2 className="text-base font-semibold text-[#0F172A]">
                Daily Study History ({profile.dailyStudy?.entriesCount ?? 0})
              </h2>
              {profile.dailyStudy && profile.dailyStudy.entries.length > 0 ? (
                <div className="space-y-2">
                  {profile.dailyStudy.entries.map((entry) => (
                    <div
                      key={entry.id}
                      className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-[#E2E8F0] p-3"
                    >
                      <div>
                        <div className="font-medium text-[#0F172A]">{entry.title}</div>
                        <div className="font-mono text-xs text-[#64748B]">{entry.timestamp}</div>
                      </div>
                      <StatusBadge tone={entry.status === 'SENT' ? 'present' : 'neutral'}>
                        {entry.status}
                      </StatusBadge>
                    </div>
                  ))}
                </div>
              ) : (
                <p className="text-xs text-[#64748B]">No daily study entries recorded for this student yet.</p>
              )}
            </div>
          )}

          {activeTab === 'homework' && (
            <div className="space-y-3 text-sm">
              <div className="flex items-center justify-between">
                <h2 className="text-base font-semibold text-[#0F172A]">Homework Assignments</h2>
                <span className="text-xs text-[#64748B]">
                  {profile?.homework?.totalCount ?? 0} assignment(s)
                </span>
              </div>
              {profile?.homework && profile.homework.items.length > 0 ? (
                <div className="space-y-2">
                  {profile.homework.items.map((hw) => (
                    <div
                      key={hw.id}
                      className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-[#E2E8F0] bg-[#F8FAFC] px-3 py-2 text-xs"
                    >
                      <div>
                        <span className="font-semibold text-[#0F172A]">{hw.title}</span>
                        <span className="ml-2 text-[#64748B] font-mono">{hw.timestamp}</span>
                      </div>
                      <StatusBadge
                        tone={
                          hw.status === 'COMPLETED'
                            ? 'present'
                            : hw.status === 'OVERDUE'
                              ? 'absent'
                              : 'late'
                        }
                      >
                        {hw.status.replace('_', ' ')}
                      </StatusBadge>
                    </div>
                  ))}
                </div>
              ) : (
                <p className="text-xs text-[#64748B]">
                  No homework records assigned to this student yet.
                </p>
              )}
            </div>
          )}

          {activeTab === 'monthly-reports' && (
            <div className="space-y-4 text-sm">
              <div className="flex flex-wrap items-center justify-between gap-3">
                <div>
                  <h2 className="text-base font-semibold text-[#0F172A]">Monthly Student Academic Report</h2>
                  <p className="text-xs text-[#64748B]">
                    Preview, customize next month goals, download Tamil-safe PDF, or send via WhatsApp.
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() => {
                    void downloadDirectReport('STUDENT_INDIVIDUAL', 'PDF', {
                      studentId: student.id,
                    }).then(({ blob, filename }) => {
                      const url = URL.createObjectURL(blob);
                      const a = document.createElement('a');
                      a.href = url;
                      a.download = filename ?? `${student.admissionNumber}-report.pdf`;
                      a.click();
                      URL.revokeObjectURL(url);
                    });
                  }}
                  className="inline-flex items-center gap-1.5 rounded-lg bg-[#4F46E5] px-4 py-2 text-xs font-semibold text-white hover:bg-[#4338CA]"
                >
                  <Download className="h-3.5 w-3.5" aria-hidden="true" />
                  Download Student PDF
                </button>
              </div>
              <MonthlyReportsPanel
                studentOptions={[{ id: student.id, fullName: student.fullName, admissionNumber: student.admissionNumber }]}
                batchOptions={[]}
                fixedStudentId={student.id}
              />
            </div>
          )}

          {activeTab === 'attendance' && (
            <div className="space-y-3 text-sm">
              <h2 className="text-base font-semibold text-[var(--tf-navy-800)]">Attendance Summary</h2>
              <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
                <div className="rounded-lg bg-[#DCFCE7] p-3 text-[#166534]"><div className="text-xs">Present</div><div className="text-lg font-bold">{attendance.presentCount}</div></div>
                <div className="rounded-lg bg-[#FEE2E2] p-3 text-[#991B1B]"><div className="text-xs">Absent</div><div className="text-lg font-bold">{attendance.absentCount}</div></div>
                <div className="rounded-lg bg-[#FEF3C7] p-3 text-[#92400E]"><div className="text-xs">Late</div><div className="text-lg font-bold">{attendance.lateCount}</div></div>
                <div className="rounded-lg bg-[#E0F2FE] p-3 text-[#075985]"><div className="text-xs">Leave</div><div className="text-lg font-bold">{attendance.leaveCount}</div></div>
              </div>
              {attendance.records.length > 0 ? (
                <div className="space-y-2 pt-2">
                  {attendance.records.map((item) => (
                    <div key={item.id} className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-[var(--tf-border-subtle)] p-3">
                      <div>
                        <div className="font-semibold text-[var(--tf-text-primary)]">{item.title}</div>
                        <div className="font-mono text-xs text-[var(--tf-text-secondary)]">{item.timestamp}</div>
                      </div>
                      <StatusBadge
                        tone={
                          item.status.startsWith('PRESENT')
                            ? 'present'
                            : item.status.startsWith('ABSENT')
                              ? 'absent'
                              : item.status.startsWith('LATE')
                                ? 'late'
                                : 'leave'
                        }
                      >
                        {item.status}
                      </StatusBadge>
                    </div>
                  ))}
                </div>
              ) : (
                <p className="text-xs text-[var(--tf-text-muted)]">No attendance sessions recorded yet for this student.</p>
              )}
            </div>
          )}

          {activeTab === 'fees' && (
            <div className="space-y-4 text-sm">
              <h2 className="text-base font-semibold text-[var(--tf-navy-800)]">Fee & Payment History</h2>
              <div className="grid sm:grid-cols-3 gap-3">
                <div className="rounded-lg border border-[var(--tf-border-subtle)] p-3"><div className="text-xs text-[var(--tf-text-secondary)]">Total Billed</div><div className="font-mono text-lg font-bold">{fees.currencyCode} {fees.totalBilled.toFixed(2)}</div></div>
                <div className="rounded-lg border border-[var(--tf-border-subtle)] p-3"><div className="text-xs text-[var(--tf-text-secondary)]">Total Paid</div><div className="font-mono text-lg font-bold">{fees.currencyCode} {fees.totalPaid.toFixed(2)}</div></div>
                <div className="rounded-lg border border-[var(--tf-border-subtle)] p-3"><div className="text-xs text-[var(--tf-text-secondary)]">Outstanding</div><div className="font-mono text-lg font-bold">{fees.currencyCode} {fees.outstandingBalance.toFixed(2)}</div></div>
              </div>
              {fees.invoices.length > 0 ? (
                <div className="space-y-2">
                  {fees.invoices.map((inv) => (
                    <div
                      key={inv.id}
                      className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-[var(--tf-border-subtle)] bg-[var(--tf-bg-subtle)] px-3 py-2 text-xs"
                    >
                      <span className="font-medium text-[var(--tf-text-primary)]">{inv.title}</span>
                      <div className="flex items-center gap-2">
                        <StatusBadge
                          tone={
                            inv.status === 'PAID'
                              ? 'present'
                              : inv.status === 'OVERDUE'
                                ? 'absent'
                                : inv.status === 'PARTIALLY_PAID'
                                  ? 'late'
                                  : inv.status === 'WAIVED'
                                    ? 'leave'
                                    : 'finalized'
                          }
                        >
                          {inv.status}
                        </StatusBadge>
                        <span className="font-mono text-[var(--tf-text-muted)]">Due {inv.timestamp}</span>
                      </div>
                    </div>
                  ))}
                </div>
              ) : (
                <div className="rounded-lg border border-dashed border-[var(--tf-border-input)] py-4 text-center text-xs text-[var(--tf-text-muted)]">
                  No fee invoices generated for this student yet.
                </div>
              )}
            </div>
          )}

          {activeTab === 'academics' && (
            <div className="space-y-4">
              <div>
                <h2 className="text-base font-semibold text-[var(--tf-navy-800)]">
                  Tests & Tutor Remarks
                </h2>
                <p className="mt-1 text-xs text-[var(--tf-text-secondary)]">
                  Recorded tests: {academics.testsCount} • Approved remarks: {academics.remarks.length}
                </p>
              </div>
              {academics.results.length > 0 ? (
                <div className="space-y-2">
                  {academics.results.map((item) => (
                    <div
                      key={item.id}
                      className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-[var(--tf-border-subtle)] bg-[var(--tf-bg-subtle)] px-3 py-2 text-xs"
                    >
                      <span className="font-medium text-[var(--tf-text-primary)]">{item.title}</span>
                      <div className="flex items-center gap-2">
                        <StatusBadge tone={item.status === 'AB' || item.status === 'F' ? 'absent' : 'present'}>
                          {item.status}
                        </StatusBadge>
                        <span className="font-mono text-[var(--tf-text-muted)]">{item.timestamp}</span>
                      </div>
                    </div>
                  ))}
                </div>
              ) : (
                <div className="rounded-lg border border-dashed border-[var(--tf-border-input)] py-4 text-center text-xs text-[var(--tf-text-muted)]">
                  No test scores recorded for this student yet.
                </div>
              )}
              {academics.remarks.length > 0 && (
                <div className="space-y-2 border-t border-[var(--tf-border-subtle)] pt-3">
                  <h3 className="text-xs font-bold uppercase text-[var(--tf-navy-800)]">Approved Parent-Visible Remarks</h3>
                  {academics.remarks.map((rem) => (
                    <div key={rem.id} className="rounded-lg bg-[var(--tf-blue-50)] px-3 py-2 text-xs text-[var(--tf-text-primary)]">
                      {rem.title}
                    </div>
                  ))}
                </div>
              )}
            </div>
          )}

          {activeTab === 'communications' && (
            <div className="space-y-4">
              <div>
                <h2 className="text-base font-semibold text-[var(--tf-navy-800)]">
                  Communication History
                </h2>
                <p className="mt-1 text-xs text-[var(--tf-text-secondary)]">
                  WhatsApp messages sent: {communications.notificationsCount}.
                </p>
              </div>
              {communications.messages.length > 0 ? (
                <div className="space-y-2">
                  {communications.messages.map((item) => (
                    <div
                      key={item.id}
                      className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-[var(--tf-border-subtle)] bg-[var(--tf-bg-subtle)] px-3 py-2 text-xs"
                    >
                      <span className="text-[var(--tf-text-primary)]">{item.title}</span>
                      <div className="flex items-center gap-2">
                        <StatusBadge
                          tone={
                            item.status.startsWith('DELIVERED') || item.status.startsWith('READ')
                              ? 'present'
                              : item.status.startsWith('FAILED')
                                ? 'absent'
                                : item.status.startsWith('CANCELLED')
                                  ? 'neutral'
                                  : 'finalized'
                          }
                        >
                          {item.status}
                        </StatusBadge>
                        <span className="font-mono text-[var(--tf-text-muted)]">{item.timestamp}</span>
                      </div>
                    </div>
                  ))}
                </div>
              ) : (
                <div className="rounded-lg border border-dashed border-[var(--tf-border-input)] py-4 text-center text-xs text-[var(--tf-text-muted)]">
                  No WhatsApp alerts have been recorded for this student yet.
                </div>
              )}
              <div className="border-t border-[var(--tf-border-subtle)] pt-4">
                <h3 className="text-sm font-semibold text-[var(--tf-navy-800)]">
                  Student Lifecycle & Audit History ({lifecycleHistory.length})
                </h3>
                <div className="mt-2 space-y-2">
                  {lifecycleHistory.map((item) => (
                    <div key={item.id} className="flex flex-wrap items-center justify-between gap-2 rounded-lg bg-[var(--tf-bg-canvas)] px-3 py-2 text-xs">
                      <span className="font-mono font-semibold text-[var(--tf-navy-800)]">{item.action}</span>
                      <span className="font-mono text-[var(--tf-text-secondary)]">{item.createdAt}</span>
                    </div>
                  ))}
                </div>
              </div>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
