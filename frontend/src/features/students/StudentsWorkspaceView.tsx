import React, { useCallback, useEffect, useState } from 'react';
import {
  AlertTriangle,
  CheckCircle2,
  Download,
  Eye,
  FileSpreadsheet,
  Plus,
  Search,
  Upload,
  Users,
} from 'lucide-react';
import { Modal } from '../../components/ui';
import { ApiError } from '../../shared/api/apiClient';
import { useAuth } from '../../shared/auth/AuthContext';
import { useWorkspaceMode } from '../../shared/theme/ModeContext';
import { StatusBadge } from '../../shared/ui/StatusBadge';
import { type BatchDto, type TutorDto, fetchBatches, fetchTutors } from '../batches/batchesApi';
import { StudentProfilePanel } from './StudentProfilePanel';
import {
  type DuplicateCandidate,
  type GuardianConsentStatus,
  type GuardianDto,
  type GuardianRelationship,
  type ImportStudentsResponse,
  type PreferredLanguage,
  type StudentDto,
  type StudentStatus,
  createGuardian,
  createStudent,
  downloadStudentImportTemplate,
  exportStudentsFile,
  fetchGuardians,
  fetchStudents,
  findDuplicateStudents,
  importStudentsFile,
  updateGuardian,
} from './studentsApi';

type SubView = 'students' | 'guardians';

const RELATIONSHIPS: GuardianRelationship[] = [
  'MOTHER',
  'FATHER',
  'LEGAL_GUARDIAN',
  'GRANDPARENT',
  'SIBLING',
  'RELATIVE',
  'OTHER',
];

function studentTone(status: StudentStatus) {
  if (status === 'ACTIVE') return 'present';
  if (status === 'INACTIVE') return 'late';
  return 'neutral';
}

function consentTone(status: GuardianConsentStatus) {
  if (status === 'OPTED_IN') return 'present';
  if (status === 'WITHDRAWN') return 'absent';
  return 'neutral';
}

export function StudentsWorkspaceView({
  initialStudentId,
}: {
  initialStudentId?: string | null;
} = {}) {
  const { hasPermission } = useAuth();
  const { mode } = useWorkspaceMode();
  const canViewAllStudents = hasPermission('STUDENT_VIEW_ALL');
  const canRegisterStudents = hasPermission('STUDENT_REGISTER');
  const canLoadGuardians = canViewAllStudents || canRegisterStudents;
  const assignedScope = mode === 'tutor' || !canViewAllStudents ? 'ASSIGNED' : 'ALL';

  const [subView, setSubView] = useState<SubView>('students');
  const [selectedStudentId, setSelectedStudentId] = useState<string | null>(initialStudentId ?? null);

  useEffect(() => {
    if (initialStudentId) {
      setSelectedStudentId(initialStudentId);
      setSubView('students');
    }
  }, [initialStudentId]);

  // Student filters & list
  const [query, setQuery] = useState('');
  const [statusFilter, setStatusFilter] = useState<StudentStatus | ''>('');
  const [gradeFilter, setGradeFilter] = useState('');
  const [subjectFilter, setSubjectFilter] = useState('');
  const [batchFilter, setBatchFilter] = useState('');
  const [tutorFilter, setTutorFilter] = useState('');
  const [feeStatusFilter, setFeeStatusFilter] = useState('');
  const [showAdvancedFilters, setShowAdvancedFilters] = useState(false);
  const [batches, setBatches] = useState<BatchDto[]>([]);
  const [tutors, setTutors] = useState<TutorDto[]>([]);
  const [students, setStudents] = useState<StudentDto[]>([]);
  const [loadingStudents, setLoadingStudents] = useState(true);

  // Bulk Import / Export
  const [showImportModal, setShowImportModal] = useState(false);
  const [importFile, setImportFile] = useState<File | null>(null);
  const [skipImportDuplicates, setSkipImportDuplicates] = useState(true);
  const [importing, setImporting] = useState(false);
  const [importResult, setImportResult] = useState<ImportStudentsResponse | null>(null);

  // Guardians list & filters
  const [guardianQuery, setGuardianQuery] = useState('');
  const [consentFilter, setConsentFilter] = useState<GuardianConsentStatus | ''>('');
  const [whatsappFilter, setWhatsappFilter] = useState<'' | 'true' | 'false'>('');
  const [guardians, setGuardians] = useState<GuardianDto[]>([]);

  const [banner, setBanner] = useState<{ tone: 'present' | 'absent'; text: string } | null>(null);
  const [showCreateStudent, setShowCreateStudent] = useState(false);
  const [showCreateGuardian, setShowCreateGuardian] = useState(false);

  // Create student form
  const [fullName, setFullName] = useState('');
  const [admissionNumber, setAdmissionNumber] = useState('');
  const [schoolName, setSchoolName] = useState('');
  const [educationBoard, setEducationBoard] = useState('');
  const [grade, setGrade] = useState('');
  const [subjectsText, setSubjectsText] = useState('');
  const [assignedTutorId, setAssignedTutorId] = useState('');
  const [joiningDate, setJoiningDate] = useState(() => new Date().toISOString().slice(0, 10));
  const [dateOfBirth, setDateOfBirth] = useState('');
  const [altContact, setAltContact] = useState('');
  const [monthlyFeeAmount, setMonthlyFeeAmount] = useState('');
  const [feeDueDay, setFeeDueDay] = useState('5');
  const [autoGenerateFee, setAutoGenerateFee] = useState(true);
  const [duplicateWarnings, setDuplicateWarnings] = useState<DuplicateCandidate[]>([]);
  const [guardianAttachMode, setGuardianAttachMode] = useState<'none' | 'existing' | 'new'>('new');
  const [existingGuardianId, setExistingGuardianId] = useState('');
  const [relationship, setRelationship] = useState<GuardianRelationship>('MOTHER');
  const [gName, setGName] = useState('');
  const [gPhone, setGPhone] = useState('');
  const [gSecondaryPhone, setGSecondaryPhone] = useState('');
  const [gWhatsappEnabled, setGWhatsappEnabled] = useState(true);
  const [gConsentStatus, setGConsentStatus] = useState<GuardianConsentStatus>('OPTED_IN');
  const [gPreferredLanguage, setGPreferredLanguage] = useState<PreferredLanguage>('en');

  // Create standalone guardian form
  const [standaloneName, setStandaloneName] = useState('');
  const [standalonePhone, setStandalonePhone] = useState('');
  const [standaloneSecondary, setStandaloneSecondary] = useState('');
  const [standaloneEmail, setStandaloneEmail] = useState('');
  const [standaloneWhatsapp, setStandaloneWhatsapp] = useState(true);
  const [standaloneConsent, setStandaloneConsent] = useState<GuardianConsentStatus>('OPTED_IN');
  const [standaloneLanguage, setStandaloneLanguage] = useState<PreferredLanguage>('en');

  const loadStudents = useCallback(async () => {
    setLoadingStudents(true);
    try {
      const page = await fetchStudents({
        query,
        status: statusFilter,
        grade: gradeFilter,
        subject: subjectFilter,
        batchId: batchFilter || undefined,
        tutorId: tutorFilter || undefined,
        feeStatus: feeStatusFilter || undefined,
        scope: assignedScope,
        page: 0,
        size: 50,
      });
      setStudents(page.items);
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof Error ? err.message : 'Unable to load students.',
      });
    } finally {
      setLoadingStudents(false);
    }
  }, [query, statusFilter, gradeFilter, subjectFilter, batchFilter, tutorFilter, feeStatusFilter, assignedScope]);

  const loadGuardians = useCallback(async () => {
    if (!canLoadGuardians) {
      return;
    }
    try {
      const page = await fetchGuardians({
        query: guardianQuery,
        consentStatus: consentFilter,
        whatsappEnabled: whatsappFilter,
        page: 0,
        size: 50,
      });
      setGuardians(page.items);
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof Error ? err.message : 'Unable to load guardians.',
      });
    }
  }, [guardianQuery, consentFilter, whatsappFilter, canLoadGuardians]);

  useEffect(() => {
    void loadStudents();
  }, [loadStudents]);

  useEffect(() => {
    void loadGuardians();
  }, [loadGuardians]);

  useEffect(() => {
    if (!showAdvancedFilters && !showCreateStudent) return;
    if (batches.length > 0 && tutors.length > 0) return;
    void Promise.all([
      fetchBatches({ scope: assignedScope, page: 0, size: 100 }).catch(() => ({ items: [] as BatchDto[] })),
      canViewAllStudents ? fetchTutors().catch(() => [] as TutorDto[]) : Promise.resolve([] as TutorDto[]),
    ]).then(([bPage, tList]) => {
      setBatches(bPage.items);
      setTutors(tList);
    });
  }, [showAdvancedFilters, showCreateStudent, assignedScope, canViewAllStudents, batches.length, tutors.length]);

  useEffect(() => {
    if (!showCreateStudent) {
      setDuplicateWarnings([]);
      return;
    }
    const nameTrim = fullName.trim();
    const phoneDigits = gPhone.replace(/[^0-9]/g, '');
    if (nameTrim.length < 3 && phoneDigits.length < 8) {
      setDuplicateWarnings([]);
      return;
    }
    const timer = window.setTimeout(() => {
      void findDuplicateStudents({
        fullName: nameTrim.length >= 3 ? nameTrim : undefined,
        phone: phoneDigits.length >= 8 ? gPhone : undefined,
      })
        .then(setDuplicateWarnings)
        .catch(() => setDuplicateWarnings([]));
    }, 300);
    return () => window.clearTimeout(timer);
  }, [showCreateStudent, fullName, gPhone]);

  const handleDownloadTemplate = async (format: 'csv' | 'xlsx') => {
    try {
      const { blob, filename } = await downloadStudentImportTemplate(format);
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = filename ?? `student-import-template.${format}`;
      a.click();
      URL.revokeObjectURL(url);
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof Error ? err.message : 'Unable to download template.',
      });
    }
  };

  const handleExportStudents = async (format: 'csv' | 'xlsx') => {
    try {
      const { blob, filename } = await exportStudentsFile({
        format,
        query,
        status: statusFilter,
        grade: gradeFilter,
        subject: subjectFilter,
        batchId: batchFilter || undefined,
        tutorId: tutorFilter || undefined,
        feeStatus: feeStatusFilter || undefined,
        scope: assignedScope,
      });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = filename ?? `students-export.${format}`;
      a.click();
      URL.revokeObjectURL(url);
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof Error ? err.message : 'Unable to export student records.',
      });
    }
  };

  const handleBulkImportSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!importFile) return;
    setImporting(true);
    setBanner(null);
    try {
      const res = await importStudentsFile(importFile, skipImportDuplicates);
      setImportResult(res);
      setBanner({
        tone: 'present',
        text: `Imported ${res.createdCount} student(s) (${res.skippedDuplicatesCount} duplicates skipped, ${res.errorCount} errors).`,
      });
      await Promise.all([loadStudents(), loadGuardians()]);
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Bulk import failed.',
      });
    } finally {
      setImporting(false);
    }
  };

  const handleCreateStudent = async (e: React.FormEvent) => {
    e.preventDefault();
    setBanner(null);
    try {
      const guardianAttachments =
        guardianAttachMode === 'none'
          ? []
          : guardianAttachMode === 'existing'
            ? [
                {
                  existingGuardianId,
                  relationship,
                  primaryContact: true,
                  receivesNotifications: true,
                },
              ]
            : [
                {
                  newGuardian: {
                    fullName: gName,
                    primaryPhone: gPhone,
                    secondaryPhone: gSecondaryPhone || undefined,
                    whatsappEnabled: gWhatsappEnabled,
                    consentStatus: gConsentStatus,
                    consentSource: 'ADMISSION_FORM',
                    preferredLanguage: gPreferredLanguage,
                  },
                  relationship,
                  primaryContact: true,
                  receivesNotifications: true,
                },
              ];

      const parsedFee = monthlyFeeAmount.trim() ? Number.parseFloat(monthlyFeeAmount) : undefined;
      const parsedDueDay = feeDueDay.trim() ? Number.parseInt(feeDueDay, 10) : undefined;

      const created = await createStudent({
        fullName,
        admissionNumber: admissionNumber.trim() || undefined,
        schoolName: schoolName || undefined,
        educationBoard: educationBoard || undefined,
        grade,
        subjects: subjectsText
          .split(',')
          .map((s) => s.trim())
          .filter(Boolean),
        assignedTutorId: assignedTutorId || undefined,
        joiningDate,
        dateOfBirth: dateOfBirth || undefined,
        alternativeContactNumber: altContact || undefined,
        preferredLanguage: gPreferredLanguage,
        monthlyFeeAmount: parsedFee !== undefined && !Number.isNaN(parsedFee) ? parsedFee : undefined,
        feeDueDay: parsedDueDay !== undefined && !Number.isNaN(parsedDueDay) ? parsedDueDay : undefined,
        autoGenerateFee,
        guardians: guardianAttachments,
      });

      setShowCreateStudent(false);
      setFullName('');
      setAdmissionNumber('');
      setSchoolName('');
      setEducationBoard('');
      setGrade('');
      setSubjectsText('');
      setAssignedTutorId('');
      setDateOfBirth('');
      setAltContact('');
      setMonthlyFeeAmount('');
      setFeeDueDay('5');
      setAutoGenerateFee(true);
      setDuplicateWarnings([]);
      setGName('');
      setGPhone('');
      setGSecondaryPhone('');
      setGPreferredLanguage('en');
      setBanner({
        tone: 'present',
        text: `Student "${created.fullName}" (#${created.admissionNumber}) registered.`,
      });
      await Promise.all([loadStudents(), loadGuardians()]);
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Failed to register student.',
      });
    }
  };

  const handleCreateStandaloneGuardian = async (e: React.FormEvent) => {
    e.preventDefault();
    setBanner(null);
    try {
      const created = await createGuardian({
        fullName: standaloneName,
        primaryPhone: standalonePhone,
        secondaryPhone: standaloneSecondary || undefined,
        email: standaloneEmail || undefined,
        whatsappEnabled: standaloneWhatsapp,
        consentStatus: standaloneConsent,
        consentSource: 'GUARDIAN_DIRECTORY',
        preferredLanguage: standaloneLanguage,
      });
      setShowCreateGuardian(false);
      setStandaloneName('');
      setStandalonePhone('');
      setStandaloneSecondary('');
      setStandaloneEmail('');
      setStandaloneLanguage('en');
      setBanner({ tone: 'present', text: `Guardian "${created.fullName}" created.` });
      await loadGuardians();
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Failed to create guardian.',
      });
    }
  };

  const handleQuickConsentToggle = async (g: GuardianDto) => {
    const next: GuardianConsentStatus = g.consentStatus === 'OPTED_IN' ? 'WITHDRAWN' : 'OPTED_IN';
    try {
      await updateGuardian(g.id, {
        consentStatus: next,
        consentSource: next === 'WITHDRAWN' ? 'GUARDIAN_OPT_OUT' : 'ADMIN_UPDATE',
      });
      await Promise.all([loadGuardians(), loadStudents()]);
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof Error ? err.message : 'Unable to update consent.',
      });
    }
  };

  if (selectedStudentId) {
    return (
      <StudentProfilePanel
        studentId={selectedStudentId}
        onBack={() => setSelectedStudentId(null)}
        onChanged={() => {
          void loadStudents();
          void loadGuardians();
        }}
      />
    );
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold text-[var(--tf-navy-900)]">Students & Guardians</h1>
          <p className="text-sm text-[var(--tf-text-secondary)]">
            Tenant-isolated student profiles, sibling/guardian links, messaging consent, and lifecycle archival.
          </p>
        </div>

        <div className="flex flex-wrap gap-2">
          <button
            type="button"
            onClick={() => setSubView('students')}
            className={`rounded-lg px-3 py-2 text-xs font-semibold ${
              subView === 'students'
                ? 'bg-[var(--tf-navy-900)] text-white'
                : 'border border-[var(--tf-border-input)] bg-white text-[var(--tf-text-primary)]'
            }`}
          >
            Students ({students.length})
          </button>
          {canLoadGuardians && (
            <button
              type="button"
              onClick={() => setSubView('guardians')}
              className={`rounded-lg px-3 py-2 text-xs font-semibold ${
                subView === 'guardians'
                  ? 'bg-[var(--tf-navy-900)] text-white'
                  : 'border border-[var(--tf-border-input)] bg-white text-[var(--tf-text-primary)]'
              }`}
            >
              Guardians & Consent ({guardians.length})
            </button>
          )}
        </div>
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

      {subView === 'students' && (
        <div className="space-y-4">
          {/* Search & Filters */}
          <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-4 flex flex-wrap items-center justify-between gap-3">
            <div className="flex flex-wrap items-center gap-2 flex-1">
              <div className="relative flex-1 min-w-[200px]">
                <Search className="h-4 w-4 text-[var(--tf-text-muted)] absolute left-3 top-2.5" aria-hidden="true" />
                <input
                  type="text"
                  value={query}
                  onChange={(e) => setQuery(e.target.value)}
                  placeholder="Search name, admission #, or school…"
                  aria-label="Search students"
                  className="w-full rounded-lg border border-[var(--tf-border-input)] pl-9 pr-3 py-2 text-sm"
                />
              </div>
              <select
                value={statusFilter}
                onChange={(e) => setStatusFilter(e.target.value as StudentStatus | '')}
                aria-label="Filter by student status"
                className="rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm"
              >
                <option value="">All Statuses</option>
                <option value="ACTIVE">ACTIVE</option>
                <option value="INACTIVE">INACTIVE</option>
                <option value="ARCHIVED">ARCHIVED</option>
              </select>
              <input
                type="text"
                value={gradeFilter}
                onChange={(e) => setGradeFilter(e.target.value)}
                placeholder="Grade (e.g. Grade 10)"
                aria-label="Filter by grade"
                className="w-36 rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm"
              />
              <input
                type="text"
                value={subjectFilter}
                onChange={(e) => setSubjectFilter(e.target.value)}
                placeholder="Subject"
                aria-label="Filter by subject"
                className="w-32 rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm"
              />
              <button
                type="button"
                onClick={() => setShowAdvancedFilters((v) => !v)}
                className="rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-xs font-semibold text-[#0F172A] hover:bg-[#F8FAFC]"
              >
                {showAdvancedFilters ? 'Hide Filters' : 'More Filters'}
              </button>
            </div>

            <div className="flex flex-wrap items-center gap-2">
              <button
                type="button"
                onClick={() => void handleExportStudents('csv')}
                className="inline-flex items-center gap-1 rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-xs font-semibold text-[#0F172A] hover:bg-[#F8FAFC]"
              >
                <Download className="h-3.5 w-3.5" aria-hidden="true" />
                Export CSV
              </button>
              {canRegisterStudents && (
                <>
                  <button
                    type="button"
                    onClick={() => {
                      setImportResult(null);
                      setShowImportModal(true);
                    }}
                    className="inline-flex items-center gap-1 rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-xs font-semibold text-[#0F172A] hover:bg-[#F8FAFC]"
                  >
                    <Upload className="h-3.5 w-3.5" aria-hidden="true" />
                    Bulk Import
                  </button>
                  <button
                    type="button"
                    onClick={() => setShowCreateStudent((v) => !v)}
                    className="inline-flex items-center gap-1.5 rounded-lg bg-[var(--tf-mode-primary)] px-4 py-2 text-sm font-semibold text-white hover:bg-[var(--tf-mode-primary-hover)]"
                  >
                    <Plus className="h-4 w-4" aria-hidden="true" />
                    Register Student
                  </button>
                </>
              )}
            </div>
          </div>

          {showAdvancedFilters && (
            <div className="rounded-xl border border-[#E2E8F0] bg-white p-3.5 grid gap-3 sm:grid-cols-3">
              <select
                value={batchFilter}
                onChange={(e) => setBatchFilter(e.target.value)}
                aria-label="Filter by batch"
                className="rounded-lg border border-[#E2E8F0] bg-white px-3 py-2 text-xs font-medium"
              >
                <option value="">All Batches</option>
                {batches.map((b) => (
                  <option key={b.id} value={b.id}>
                    {b.name} ({b.grade})
                  </option>
                ))}
              </select>
              <select
                value={tutorFilter}
                onChange={(e) => setTutorFilter(e.target.value)}
                aria-label="Filter by tutor"
                className="rounded-lg border border-[#E2E8F0] bg-white px-3 py-2 text-xs font-medium"
              >
                <option value="">All Tutors</option>
                {tutors.map((t) => (
                  <option key={t.id} value={t.id}>
                    {t.fullName}
                  </option>
                ))}
              </select>
              <select
                value={feeStatusFilter}
                onChange={(e) => setFeeStatusFilter(e.target.value)}
                aria-label="Filter by fee status"
                className="rounded-lg border border-[#E2E8F0] bg-white px-3 py-2 text-xs font-medium"
              >
                <option value="">All Fee Statuses</option>
                <option value="PAID">Paid</option>
                <option value="UNPAID">Unpaid</option>
                <option value="OVERDUE">Overdue</option>
              </select>
            </div>
          )}

          {/* Create Student Form */}
          {showCreateStudent && (
            <form onSubmit={handleCreateStudent} className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-6 space-y-5">
              <h2 className="text-base font-semibold text-[var(--tf-navy-800)]">Register New Student</h2>

              {duplicateWarnings.length > 0 && (
                <div
                  role="status"
                  className="rounded-lg border border-[#FCD34D] bg-[#FFFBEB] p-3 text-xs text-[#92400E] space-y-1"
                >
                  <div className="font-semibold">Possible duplicate student record(s) detected:</div>
                  <ul className="list-disc pl-4">
                    {duplicateWarnings.map((d) => (
                      <li key={d.studentId}>
                        {d.fullName} (#{d.admissionNumber}, {d.grade}) — {d.matchedOn}
                      </li>
                    ))}
                  </ul>
                </div>
              )}

              <div className="grid gap-4 sm:grid-cols-3">
                <div>
                  <label htmlFor="s-name" className="block text-xs font-semibold">Student Name *</label>
                  <input id="s-name" type="text" required value={fullName} onChange={(e) => setFullName(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
                </div>
                <div>
                  <label htmlFor="s-adm" className="block text-xs font-semibold">Student ID (leave blank to auto-generate)</label>
                  <input id="s-adm" type="text" value={admissionNumber} onChange={(e) => setAdmissionNumber(e.target.value)} placeholder="Auto (e.g. ST001)" className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
                </div>
                <div>
                  <label htmlFor="s-grade" className="block text-xs font-semibold">Standard / Grade *</label>
                  <input id="s-grade" type="text" required value={grade} onChange={(e) => setGrade(e.target.value)} placeholder="Grade 10" className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
                </div>
                <div>
                  <label htmlFor="s-school" className="block text-xs font-semibold">School Name</label>
                  <input id="s-school" type="text" value={schoolName} onChange={(e) => setSchoolName(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
                </div>
                <div>
                  <label htmlFor="s-board" className="block text-xs font-semibold">Education Board</label>
                  <select id="s-board" value={educationBoard} onChange={(e) => setEducationBoard(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm">
                    <option value="">Select board…</option>
                    <option value="TN_STATE">Tamil Nadu State Board</option>
                    <option value="CBSE">CBSE</option>
                    <option value="ICSE">ICSE</option>
                    <option value="CUSTOM">Custom</option>
                  </select>
                </div>
                <div>
                  <label htmlFor="s-subjects" className="block text-xs font-semibold">Subjects (comma-separated)</label>
                  <input id="s-subjects" type="text" value={subjectsText} onChange={(e) => setSubjectsText(e.target.value)} placeholder="Mathematics, Physics" className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
                </div>
                <div>
                  <label htmlFor="s-tutor" className="block text-xs font-semibold">Assigned Tutor</label>
                  <select id="s-tutor" value={assignedTutorId} onChange={(e) => setAssignedTutorId(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm">
                    <option value="">Assign later…</option>
                    {tutors.map((t) => (
                      <option key={t.id} value={t.id}>{t.fullName}</option>
                    ))}
                  </select>
                </div>
                <div>
                  <label htmlFor="s-alt-contact" className="block text-xs font-semibold">Alternative Contact</label>
                  <input id="s-alt-contact" type="tel" value={altContact} onChange={(e) => setAltContact(e.target.value)} placeholder="+91 9876500000" className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
                </div>
                <div className="grid grid-cols-2 gap-2">
                  <div>
                    <label htmlFor="s-join" className="block text-xs font-semibold">Joining Date *</label>
                    <input id="s-join" type="date" required value={joiningDate} onChange={(e) => setJoiningDate(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
                  </div>
                  <div>
                    <label htmlFor="s-dob" className="block text-xs font-semibold">DOB (optional)</label>
                    <input id="s-dob" type="date" value={dateOfBirth} onChange={(e) => setDateOfBirth(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
                  </div>
                </div>
                <div>
                  <label htmlFor="s-monthly-fee" className="block text-xs font-semibold">Monthly Tuition Fee</label>
                  <input
                    id="s-monthly-fee"
                    type="number"
                    min="0"
                    step="0.01"
                    value={monthlyFeeAmount}
                    onChange={(e) => setMonthlyFeeAmount(e.target.value)}
                    placeholder="e.g. 1500.00"
                    className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 font-mono text-sm"
                  />
                </div>
                <div>
                  <label htmlFor="s-fee-due-day" className="block text-xs font-semibold">Fee Paying Day (1–28)</label>
                  <input
                    id="s-fee-due-day"
                    type="number"
                    min="1"
                    max="28"
                    value={feeDueDay}
                    onChange={(e) => setFeeDueDay(e.target.value)}
                    className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 font-mono text-sm"
                  />
                </div>
                <div className="flex items-end pb-2">
                  <label className="inline-flex items-center gap-2 text-xs font-semibold">
                    <input type="checkbox" checked={autoGenerateFee} onChange={(e) => setAutoGenerateFee(e.target.checked)} />
                    Auto-generate monthly fee & reminders
                  </label>
                </div>
              </div>

              <div className="border-t border-[var(--tf-border-subtle)] pt-4 space-y-3">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <span className="text-sm font-semibold text-[var(--tf-navy-800)]">Primary Guardian</span>
                  <div className="flex gap-2 text-xs">
                    {(['new', 'existing', 'none'] as const).map((m) => (
                      <button
                        key={m}
                        type="button"
                        onClick={() => setGuardianAttachMode(m)}
                        className={`rounded-md px-2.5 py-1 font-semibold ${
                          guardianAttachMode === m
                            ? 'bg-[var(--tf-blue-100)] text-[var(--tf-navy-900)]'
                            : 'bg-[var(--tf-bg-subtle)] text-[var(--tf-text-secondary)]'
                        }`}
                      >
                        {m === 'new' ? 'New Guardian' : m === 'existing' ? 'Existing (Sibling)' : 'Skip for Now'}
                      </button>
                    ))}
                  </div>
                </div>

                {guardianAttachMode === 'existing' && (
                  <div className="grid gap-3 sm:grid-cols-2">
                    <select
                      value={existingGuardianId}
                      onChange={(e) => setExistingGuardianId(e.target.value)}
                      required
                      aria-label="Select existing guardian"
                      className="rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm"
                    >
                      <option value="">Choose existing guardian…</option>
                      {guardians.map((g) => (
                        <option key={g.id} value={g.id}>
                          {g.fullName} ({g.primaryPhone})
                        </option>
                      ))}
                    </select>
                    <select
                      value={relationship}
                      onChange={(e) => setRelationship(e.target.value as GuardianRelationship)}
                      aria-label="Guardian relationship"
                      className="rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm"
                    >
                      {RELATIONSHIPS.map((r) => <option key={r} value={r}>{r}</option>)}
                    </select>
                  </div>
                )}

                {guardianAttachMode === 'new' && (
                  <div className="grid gap-3 sm:grid-cols-3">
                    <div>
                      <label htmlFor="s-g-name" className="block text-xs font-semibold">Guardian Name *</label>
                      <input id="s-g-name" type="text" required value={gName} onChange={(e) => setGName(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
                    </div>
                    <div>
                      <label htmlFor="s-g-phone" className="block text-xs font-semibold">Primary Phone *</label>
                      <input id="s-g-phone" type="tel" required value={gPhone} onChange={(e) => setGPhone(e.target.value)} placeholder="+91 9876543210" className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
                    </div>
                    <div>
                      <label htmlFor="s-g-rel" className="block text-xs font-semibold">Relationship</label>
                      <select id="s-g-rel" value={relationship} onChange={(e) => setRelationship(e.target.value as GuardianRelationship)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm">
                        {RELATIONSHIPS.map((r) => <option key={r} value={r}>{r}</option>)}
                      </select>
                    </div>
                    <div>
                      <label htmlFor="s-g-sec" className="block text-xs font-semibold">Secondary Phone</label>
                      <input id="s-g-sec" type="tel" value={gSecondaryPhone} onChange={(e) => setGSecondaryPhone(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
                    </div>
                    <div>
                      <label htmlFor="s-g-consent" className="block text-xs font-semibold">WhatsApp Consent</label>
                      <select id="s-g-consent" value={gConsentStatus} onChange={(e) => setGConsentStatus(e.target.value as GuardianConsentStatus)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm">
                        <option value="OPTED_IN">OPTED_IN</option>
                        <option value="NOT_ASKED">NOT_ASKED</option>
                        <option value="WITHDRAWN">WITHDRAWN</option>
                      </select>
                    </div>
                    <div>
                      <label htmlFor="s-g-lang" className="block text-xs font-semibold">Parent Language</label>
                      <select
                        id="s-g-lang"
                        value={gPreferredLanguage}
                        onChange={(e) => setGPreferredLanguage(e.target.value as PreferredLanguage)}
                        className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm"
                      >
                        <option value="en">English (en)</option>
                        <option value="ta">Tamil — தமிழ் (ta)</option>
                        <option value="tanglish">Tanglish (tanglish)</option>
                      </select>
                    </div>
                    <div className="flex items-end pb-2 sm:col-span-3">
                      <label className="inline-flex items-center gap-2 text-xs font-semibold">
                        <input type="checkbox" checked={gWhatsappEnabled} onChange={(e) => setGWhatsappEnabled(e.target.checked)} />
                        WhatsApp Enabled
                      </label>
                    </div>
                  </div>
                )}
              </div>

              <div className="flex justify-end gap-2">
                <button type="button" onClick={() => setShowCreateStudent(false)} className="rounded-lg border border-[var(--tf-border-input)] px-4 py-2 text-xs font-semibold">
                  Cancel
                </button>
                <button type="submit" className="rounded-lg bg-[var(--tf-blue-600)] px-4 py-2 text-xs font-semibold text-white hover:bg-[var(--tf-blue-700)]">
                  Save Student
                </button>
              </div>
            </form>
          )}

          {/* Student Table */}
          <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white overflow-x-auto">
            <table className="w-full text-left text-sm">
              <thead className="bg-[var(--tf-bg-subtle)] text-xs text-[var(--tf-text-secondary)]">
                <tr>
                  <th className="px-4 py-3 font-semibold">Student</th>
                  <th className="px-4 py-3 font-semibold">Grade & Subjects</th>
                  <th className="px-4 py-3 font-semibold">Guardians</th>
                  <th className="px-4 py-3 font-semibold">Status</th>
                  <th className="px-4 py-3 font-semibold text-right">Profile</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[var(--tf-border-subtle)]">
                {students.map((s) => (
                  <tr key={s.id} className="hover:bg-[var(--tf-blue-50)]/40">
                    <td className="px-4 py-3">
                      <div className="font-semibold text-[var(--tf-text-primary)]">{s.fullName}</div>
                      <div className="font-mono text-xs text-[var(--tf-text-secondary)]">
                        #{s.admissionNumber} {s.schoolName ? `• ${s.schoolName}` : ''}
                      </div>
                    </td>
                    <td className="px-4 py-3 text-xs">
                      <div className="font-semibold text-[var(--tf-navy-800)]">{s.grade}</div>
                      <div className="text-[var(--tf-text-secondary)]">{s.subjects.join(', ') || '—'}</div>
                      {s.monthlyFeeAmount != null && s.monthlyFeeAmount > 0 && (
                        <div className="mt-0.5 font-mono text-[11px] font-semibold text-[#166534]">
                          Fee: {s.monthlyFeeAmount.toFixed(2)} • Due Day {s.feeDueDay ?? 10}
                        </div>
                      )}
                    </td>
                    <td className="px-4 py-3 text-xs">
                      {s.guardians.length === 0 ? (
                        <span className="text-[var(--tf-text-muted)]">No guardian linked</span>
                      ) : (
                        <div className="space-y-1">
                          {s.guardians.map((g) => (
                            <div key={g.guardianId} className="flex flex-wrap items-center gap-1.5">
                              <span className="font-medium text-[var(--tf-text-primary)]">{g.fullName}</span>
                              <span className="font-mono text-[var(--tf-text-secondary)]">{g.primaryPhone}</span>
                              <StatusBadge tone={g.preferredLanguage === 'ta' ? 'finalized' : 'neutral'}>
                                {g.preferredLanguage === 'ta' ? 'Tamil' : 'EN'}
                              </StatusBadge>
                              <StatusBadge tone={consentTone(g.consentStatus)}>{g.consentStatus}</StatusBadge>
                            </div>
                          ))}
                        </div>
                      )}
                    </td>
                    <td className="px-4 py-3">
                      <StatusBadge tone={studentTone(s.status)}>{s.status}</StatusBadge>
                    </td>
                    <td className="px-4 py-3 text-right">
                      <button
                        type="button"
                        onClick={() => setSelectedStudentId(s.id)}
                        className="inline-flex items-center gap-1 rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-1.5 text-xs font-semibold text-[var(--tf-text-primary)] hover:bg-[var(--tf-bg-subtle)]"
                      >
                        <Eye className="h-3.5 w-3.5" aria-hidden="true" />
                        View Profile
                      </button>
                    </td>
                  </tr>
                ))}
                {!loadingStudents && students.length === 0 && (
                  <tr>
                    <td colSpan={5} className="px-4 py-8 text-center text-sm text-[var(--tf-text-muted)]">
                      No students match the current filters.
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {subView === 'guardians' && (
        <div className="space-y-4">
          <div className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-4 flex flex-wrap items-center justify-between gap-3">
            <div className="flex flex-wrap items-center gap-2 flex-1">
              <input
                type="text"
                value={guardianQuery}
                onChange={(e) => setGuardianQuery(e.target.value)}
                placeholder="Search guardian name or phone…"
                aria-label="Search guardians"
                className="flex-1 min-w-[200px] rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm"
              />
              <select
                value={consentFilter}
                onChange={(e) => setConsentFilter(e.target.value as GuardianConsentStatus | '')}
                aria-label="Filter by consent"
                className="rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm"
              >
                <option value="">All Consent States</option>
                <option value="OPTED_IN">OPTED_IN</option>
                <option value="NOT_ASKED">NOT_ASKED</option>
                <option value="WITHDRAWN">WITHDRAWN</option>
              </select>
              <select
                value={whatsappFilter}
                onChange={(e) => setWhatsappFilter(e.target.value as '' | 'true' | 'false')}
                aria-label="Filter by WhatsApp"
                className="rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm"
              >
                <option value="">All WhatsApp Modes</option>
                <option value="true">WhatsApp Enabled</option>
                <option value="false">No WhatsApp</option>
              </select>
            </div>
            <button
              type="button"
              onClick={() => setShowCreateGuardian((v) => !v)}
              className="inline-flex items-center gap-1.5 rounded-lg bg-[var(--tf-mode-primary)] px-4 py-2 text-sm font-semibold text-white"
            >
              <Users className="h-4 w-4" aria-hidden="true" />
              Add Guardian
            </button>
          </div>

          {showCreateGuardian && (
            <form onSubmit={handleCreateStandaloneGuardian} className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 grid gap-3 sm:grid-cols-3">
              <div>
                <label htmlFor="sg-name" className="block text-xs font-semibold">Full Name *</label>
                <input id="sg-name" type="text" required value={standaloneName} onChange={(e) => setStandaloneName(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
              </div>
              <div>
                <label htmlFor="sg-phone" className="block text-xs font-semibold">Primary Phone *</label>
                <input id="sg-phone" type="tel" required value={standalonePhone} onChange={(e) => setStandalonePhone(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
              </div>
              <div>
                <label htmlFor="sg-sec" className="block text-xs font-semibold">Secondary Phone</label>
                <input id="sg-sec" type="tel" value={standaloneSecondary} onChange={(e) => setStandaloneSecondary(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
              </div>
              <div>
                <label htmlFor="sg-email" className="block text-xs font-semibold">Email</label>
                <input id="sg-email" type="email" value={standaloneEmail} onChange={(e) => setStandaloneEmail(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
              </div>
              <div>
                <label htmlFor="sg-consent" className="block text-xs font-semibold">Consent Status</label>
                <select id="sg-consent" value={standaloneConsent} onChange={(e) => setStandaloneConsent(e.target.value as GuardianConsentStatus)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm">
                  <option value="OPTED_IN">OPTED_IN</option>
                  <option value="NOT_ASKED">NOT_ASKED</option>
                  <option value="WITHDRAWN">WITHDRAWN</option>
                </select>
              </div>
              <div>
                <label htmlFor="sg-lang" className="block text-xs font-semibold">Parent Language</label>
                <select id="sg-lang" value={standaloneLanguage} onChange={(e) => setStandaloneLanguage(e.target.value as PreferredLanguage)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-sm">
                  <option value="en">English (en)</option>
                  <option value="ta">Tamil — தமிழ் (ta)</option>
                  <option value="tanglish">Tanglish (tanglish)</option>
                </select>
              </div>
              <div className="flex items-end justify-between gap-2 pb-1 sm:col-span-3">
                <label className="inline-flex items-center gap-1.5 text-xs font-semibold">
                  <input type="checkbox" checked={standaloneWhatsapp} onChange={(e) => setStandaloneWhatsapp(e.target.checked)} />
                  WhatsApp
                </label>
                <button type="submit" className="rounded-lg bg-[var(--tf-blue-600)] px-4 py-2 text-xs font-semibold text-white">Save Guardian</button>
              </div>
            </form>
          )}

          <div className="grid gap-4 md:grid-cols-2">
            {guardians.map((g) => (
              <div key={g.id} className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-4 space-y-2">
                <div className="flex items-start justify-between gap-2">
                  <div>
                    <div className="font-semibold text-[var(--tf-text-primary)]">{g.fullName}</div>
                    <div className="font-mono text-xs text-[var(--tf-text-secondary)]">
                      {g.primaryPhone} {g.secondaryPhone ? `• Alt ${g.secondaryPhone}` : ''}
                    </div>
                  </div>
                  <div className="flex items-center gap-1.5">
                    <StatusBadge tone={g.preferredLanguage === 'ta' ? 'finalized' : 'neutral'}>
                      {g.preferredLanguage === 'ta' ? 'Tamil' : 'English'}
                    </StatusBadge>
                    <StatusBadge tone={g.whatsappEnabled ? 'leave' : 'neutral'}>
                      {g.whatsappEnabled ? 'WhatsApp' : 'No WhatsApp'}
                    </StatusBadge>
                    <StatusBadge tone={consentTone(g.consentStatus)}>{g.consentStatus}</StatusBadge>
                  </div>
                </div>
                <div className="text-xs text-[var(--tf-text-secondary)]">
                  Linked Students ({g.students.length}):{' '}
                  {g.students.length > 0
                    ? g.students.map((s) => `${s.fullName} (#${s.admissionNumber})`).join(', ')
                    : 'None'}
                </div>
                <div className="pt-1 flex justify-end">
                  <button
                    type="button"
                    onClick={() => void handleQuickConsentToggle(g)}
                    className="rounded-md border border-[var(--tf-border-input)] px-2.5 py-1 text-xs font-semibold text-[var(--tf-text-primary)]"
                  >
                    {g.consentStatus === 'OPTED_IN' ? 'Withdraw Consent' : 'Mark Opted In'}
                  </button>
                </div>
              </div>
            ))}
          </div>
        </div>
      )}

      <Modal
        open={showImportModal}
        onClose={() => setShowImportModal(false)}
        title="Bulk Import Students (CSV / Excel)"
        description="Download the template, fill student & parent rows, and upload without overwriting existing students."
      >
        <form onSubmit={handleBulkImportSubmit} className="space-y-4">
          <div className="flex flex-wrap gap-2">
            <button
              type="button"
              onClick={() => void handleDownloadTemplate('csv')}
              className="inline-flex items-center gap-1.5 rounded-lg border border-[#E2E8F0] bg-[#F8FAFC] px-3 py-1.5 text-xs font-semibold text-[#0F172A] hover:bg-[#F1F5F9]"
            >
              <Download className="h-3.5 w-3.5" aria-hidden="true" />
              Download CSV Template
            </button>
            <button
              type="button"
              onClick={() => void handleDownloadTemplate('xlsx')}
              className="inline-flex items-center gap-1.5 rounded-lg border border-[#E2E8F0] bg-[#F8FAFC] px-3 py-1.5 text-xs font-semibold text-[#0F172A] hover:bg-[#F1F5F9]"
            >
              <FileSpreadsheet className="h-3.5 w-3.5" aria-hidden="true" />
              Download Excel (.xlsx) Template
            </button>
          </div>

          <div>
            <label htmlFor="bulk-import-file" className="block text-xs font-semibold text-[#0F172A]">
              Upload CSV or XLSX File
            </label>
            <input
              id="bulk-import-file"
              type="file"
              accept=".csv,.xlsx,text/csv,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
              onChange={(e) => setImportFile(e.target.files?.[0] ?? null)}
              className="mt-1 w-full rounded-lg border border-[#E2E8F0] px-3 py-2 text-xs"
            />
          </div>

          <label className="inline-flex items-center gap-2 text-xs font-medium text-[#0F172A]">
            <input
              type="checkbox"
              checked={skipImportDuplicates}
              onChange={(e) => setSkipImportDuplicates(e.target.checked)}
            />
            Skip rows matching existing student name or parent phone
          </label>

          {importResult && (
            <div className="rounded-lg border border-[#E2E8F0] bg-[#F8FAFC] p-3 text-xs space-y-1">
              <div className="font-semibold text-[#0F172A]">
                Processed {importResult.totalRows} row(s): {importResult.createdCount} created,{' '}
                {importResult.skippedDuplicatesCount} skipped, {importResult.errorCount} errors
              </div>
              {importResult.errors.length > 0 && (
                <ul className="list-disc pl-4 text-[#DC2626]">
                  {importResult.errors.map((err) => (
                    <li key={`${err.rowNumber}-${err.studentName}`}>
                      Row {err.rowNumber} ({err.studentName}): {err.reason}
                    </li>
                  ))}
                </ul>
              )}
            </div>
          )}

          <div className="flex justify-end gap-2">
            <button
              type="button"
              onClick={() => setShowImportModal(false)}
              className="rounded-lg border border-[#E2E8F0] px-3 py-1.5 text-xs font-semibold"
            >
              Close
            </button>
            <button
              type="submit"
              disabled={!importFile || importing}
              className="rounded-lg bg-[#4F46E5] px-4 py-1.5 text-xs font-semibold text-white hover:bg-[#4338CA] disabled:opacity-50"
            >
              {importing ? 'Importing…' : 'Start Import'}
            </button>
          </div>
        </form>
      </Modal>
    </div>
  );
}
