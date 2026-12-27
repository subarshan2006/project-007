import React, { useCallback, useEffect, useState } from 'react';
import {
  AlertTriangle,
  CheckCircle2,
  Edit3,
  KeyRound,
  Plus,
  RefreshCw,
  ShieldAlert,
  UserCheck,
  UserX,
  Users,
} from 'lucide-react';
import { Modal } from '../../components/ui';
import { ApiError } from '../../shared/api/apiClient';
import { useAuth } from '../../shared/auth/AuthContext';
import { StatusBadge } from '../../shared/ui/StatusBadge';
import { type BatchDto, fetchBatches } from '../batches/batchesApi';
import {
  type PermissionCatalogDto,
  type PermissionOverrideEffect,
  type PermissionOverrideItemDto,
  type TutorAccountDto,
  createTutorAccount,
  disableTutorAccount,
  enableSelfAsTutor,
  fetchPermissionCatalog,
  fetchTutorAccounts,
  reactivateTutorAccount,
  syncTutorBatches,
  updateTutorPermissions,
  updateTutorProfile,
} from '../dashboard/dashboardApi';

export function TutorManagementView() {
  const { user: currentUser, refreshUser } = useAuth();
  const [accounts, setAccounts] = useState<TutorAccountDto[]>([]);
  const [catalog, setCatalog] = useState<PermissionCatalogDto | null>(null);
  const [batches, setBatches] = useState<BatchDto[]>([]);
  const [loading, setLoading] = useState(true);
  const [banner, setBanner] = useState<{ tone: 'present' | 'absent'; text: string } | null>(null);

  // Add Tutor Account form
  const [showCreateForm, setShowCreateForm] = useState(false);
  const [fullName, setFullName] = useState('');
  const [email, setEmail] = useState('');
  const [phone, setPhone] = useState('');
  const [password, setPassword] = useState('');
  const [subjectsText, setSubjectsText] = useState('');
  const [selectedCreateRoles, setSelectedCreateRoles] = useState<string[]>(['TUTOR']);
  const [selectedCreateBatchIds, setSelectedCreateBatchIds] = useState<string[]>([]);

  // Active editor modal/panel state
  const [editingPermissionsFor, setEditingPermissionsFor] = useState<TutorAccountDto | null>(null);
  const [editRoles, setEditRoles] = useState<string[]>([]);
  const [editOverrides, setEditOverrides] = useState<Record<string, PermissionOverrideEffect | 'DEFAULT'>>({});

  const [assigningBatchesFor, setAssigningBatchesFor] = useState<TutorAccountDto | null>(null);
  const [selectedBatchIds, setSelectedBatchIds] = useState<string[]>([]);

  const [disablingTarget, setDisablingTarget] = useState<TutorAccountDto | null>(null);
  const [replacementTutorId, setReplacementTutorId] = useState('');

  const [editingProfileFor, setEditingProfileFor] = useState<TutorAccountDto | null>(null);
  const [editProfileName, setEditProfileName] = useState('');
  const [editProfilePhone, setEditProfilePhone] = useState('');
  const [editProfileSubjects, setEditProfileSubjects] = useState('');

  const loadAll = useCallback(async () => {
    setLoading(true);
    try {
      const [acctList, cat, batchPage] = await Promise.all([
        fetchTutorAccounts(),
        fetchPermissionCatalog(),
        fetchBatches({ status: 'ACTIVE', page: 0, size: 100 }),
      ]);
      setAccounts(acctList);
      setCatalog(cat);
      setBatches(batchPage.items);
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof Error ? err.message : 'Unable to load tutor accounts and permissions.',
      });
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadAll();
  }, [loadAll]);

  const handleCreateTutor = async (e: React.FormEvent) => {
    e.preventDefault();
    setBanner(null);
    try {
      const created = await createTutorAccount({
        fullName,
        email,
        phone: phone || undefined,
        password: password || undefined,
        subjects: subjectsText.split(',').map((s) => s.trim()).filter(Boolean),
        roles: selectedCreateRoles.length > 0 ? selectedCreateRoles : ['TUTOR'],
        assignBatchIds: selectedCreateBatchIds,
      });
      setShowCreateForm(false);
      setFullName('');
      setEmail('');
      setPhone('');
      setPassword('');
      setSubjectsText('');
      setSelectedCreateRoles(['TUTOR']);
      setSelectedCreateBatchIds([]);
      setBanner({ tone: 'present', text: `Tutor account "${created.fullName}" created and activated.` });
      await loadAll();
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Failed to create tutor account.',
      });
    }
  };

  const openPermissionEditor = (acct: TutorAccountDto) => {
    setEditingPermissionsFor(acct);
    setAssigningBatchesFor(null);
    setDisablingTarget(null);
    setEditRoles([...acct.roles]);
    const overrideMap: Record<string, PermissionOverrideEffect | 'DEFAULT'> = {};
    for (const o of acct.permissionOverrides) {
      overrideMap[o.permissionCode] = o.effect;
    }
    setEditOverrides(overrideMap);
  };

  const computeBaselinePermsForRoles = (roleCodes: string[]): Set<string> => {
    const baseline = new Set<string>();
    if (!catalog) return baseline;
    for (const r of catalog.roles) {
      if (roleCodes.includes(r.code)) {
        r.permissions.forEach((p) => baseline.add(p));
      }
    }
    return baseline;
  };

  const handleSavePermissions = async () => {
    if (!editingPermissionsFor) return;
    setBanner(null);
    try {
      const overridesList: PermissionOverrideItemDto[] = Object.entries(editOverrides)
        .filter(([, effect]) => effect === 'GRANT' || effect === 'REVOKE')
        .map(([permissionCode, effect]) => ({
          permissionCode,
          effect: effect as PermissionOverrideEffect,
        }));

      const updated = await updateTutorPermissions(editingPermissionsFor.userId, {
        roles: editRoles,
        permissionOverrides: overridesList,
      });
      if (currentUser?.id === editingPermissionsFor.userId) {
        await refreshUser();
      }
      setEditingPermissionsFor(null);
      setBanner({ tone: 'present', text: `Updated roles & permissions for ${updated.fullName}.` });
      await loadAll();
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Unable to update user permissions.',
      });
    }
  };

  const openBatchAssignment = (acct: TutorAccountDto) => {
    setAssigningBatchesFor(acct);
    setEditingPermissionsFor(null);
    setDisablingTarget(null);
    setSelectedBatchIds(acct.assignedBatches.map((b) => b.batchId));
  };

  const handleSaveBatches = async () => {
    if (!assigningBatchesFor) return;
    setBanner(null);
    try {
      const updated = await syncTutorBatches(assigningBatchesFor.userId, selectedBatchIds);
      setAssigningBatchesFor(null);
      setBanner({
        tone: 'present',
        text: `Synced ${updated.assignedBatches.length} batch assignment(s) for ${updated.fullName}.`,
      });
      await loadAll();
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Failed to sync batch assignments.',
      });
    }
  };

  const handleConfirmDisable = async () => {
    if (!disablingTarget) return;
    setBanner(null);
    try {
      const res = await disableTutorAccount(disablingTarget.userId, replacementTutorId || null);
      setDisablingTarget(null);
      setReplacementTutorId('');
      setBanner({
        tone: 'present',
        text: `Disabled ${res.account.fullName}. Updated ${res.updatedBatches} batch(es) and ${res.updatedFutureSessions} future unmarked session(s).`,
      });
      await loadAll();
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Unable to disable account.',
      });
    }
  };

  const handleReactivate = async (acct: TutorAccountDto) => {
    setBanner(null);
    try {
      const updated = await reactivateTutorAccount(acct.userId);
      setBanner({ tone: 'present', text: `Reactivated ${updated.fullName}.` });
      await loadAll();
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Unable to reactivate account.',
      });
    }
  };

  const openProfileEditor = (acct: TutorAccountDto) => {
    setEditingProfileFor(acct);
    setEditProfileName(acct.fullName);
    setEditProfilePhone(acct.phone ?? '');
    setEditProfileSubjects(acct.subjects.join(', '));
  };

  const handleSaveProfile = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!editingProfileFor) return;
    setBanner(null);
    try {
      const updated = await updateTutorProfile(editingProfileFor.userId, {
        fullName: editProfileName,
        phone: editProfilePhone,
        subjects: editProfileSubjects.split(',').map((s) => s.trim()).filter(Boolean),
      });
      setEditingProfileFor(null);
      setBanner({ tone: 'present', text: `Updated staff profile for ${updated.fullName}.` });
      await loadAll();
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Unable to update staff profile.',
      });
    }
  };

  const handleEnableSelf = async () => {
    setBanner(null);
    try {
      await enableSelfAsTutor([]);
      await refreshUser();
      setBanner({ tone: 'present', text: 'Your owner/admin account is now enabled for Tutor Mode.' });
      await loadAll();
    } catch (err) {
      setBanner({
        tone: 'absent',
        text: err instanceof ApiError ? err.message : 'Failed to enable self as tutor.',
      });
    }
  };

  const activeReplacementCandidates = accounts.filter(
    (a) =>
      a.tutorProfileId &&
      a.userStatus === 'ACTIVE' &&
      a.tutorStatus === 'ACTIVE' &&
      a.userId !== disablingTarget?.userId
  );

  const baselineForEditor = computeBaselinePermsForRoles(editRoles);

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold text-[var(--tf-navy-900)]">Tutors, Roles & Granular Access</h1>
          <p className="text-sm text-[var(--tf-text-secondary)]">
            Provision tutor logins, enable solo-teacher dual mode, assign batches, and manage 9 permission groups.
          </p>
        </div>

        <div className="flex flex-wrap gap-2">
          <button
            type="button"
            onClick={() => void handleEnableSelf()}
            className="rounded-lg border border-[var(--tf-border-input)] bg-white px-3.5 py-2 text-xs font-semibold text-[var(--tf-text-primary)] hover:bg-[var(--tf-bg-subtle)]"
          >
            Enable Tutor Profile on My Account
          </button>
          <button
            type="button"
            onClick={() => setShowCreateForm((v) => !v)}
            className="inline-flex items-center gap-1.5 rounded-lg bg-[var(--tf-blue-600)] px-4 py-2 text-sm font-semibold text-white hover:bg-[var(--tf-blue-700)]"
          >
            <Plus className="h-4 w-4" aria-hidden="true" />
            Add Tutor Account
          </button>
          <button
            type="button"
            onClick={() => void loadAll()}
            disabled={loading}
            className="inline-flex items-center gap-1.5 rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-xs font-semibold"
          >
            <RefreshCw className={`h-3.5 w-3.5 ${loading ? 'animate-spin' : ''}`} aria-hidden="true" />
            Refresh
          </button>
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

      {/* Create Tutor Account Form */}
      {showCreateForm && (
        <form onSubmit={handleCreateTutor} className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-6 space-y-4">
          <h2 className="text-base font-bold text-[var(--tf-navy-900)]">Provision New Tutor User Account</h2>
          <div className="grid gap-4 sm:grid-cols-3">
            <div>
              <label htmlFor="ta-name" className="block text-xs font-semibold">Full Name *</label>
              <input id="ta-name" type="text" required value={fullName} onChange={(e) => setFullName(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
            </div>
            <div>
              <label htmlFor="ta-email" className="block text-xs font-semibold">Login Email *</label>
              <input id="ta-email" type="email" required value={email} onChange={(e) => setEmail(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
            </div>
            <div>
              <label htmlFor="ta-phone" className="block text-xs font-semibold">Phone</label>
              <input id="ta-phone" type="tel" value={phone} onChange={(e) => setPhone(e.target.value)} className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
            </div>
            <div>
              <label htmlFor="ta-pass" className="block text-xs font-semibold">Initial Password (min 8 chars)</label>
              <input id="ta-pass" type="password" minLength={8} value={password} onChange={(e) => setPassword(e.target.value)} placeholder="Auto-generated if blank" className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
            </div>
            <div className="sm:col-span-2">
              <label htmlFor="ta-subjects" className="block text-xs font-semibold">Teaching Subjects (comma-separated)</label>
              <input id="ta-subjects" type="text" value={subjectsText} onChange={(e) => setSubjectsText(e.target.value)} placeholder="Mathematics, Physics" className="mt-1 w-full rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-sm" />
            </div>
          </div>

          <div className="flex flex-wrap gap-6 pt-2">
            <div>
              <span className="block text-xs font-semibold mb-1.5">System Roles</span>
              <div className="flex gap-3 text-sm">
                {(['TUTOR', 'CENTRE_ADMIN'] as const).map((r) => (
                  <label key={r} className="inline-flex items-center gap-1.5">
                    <input
                      type="checkbox"
                      checked={selectedCreateRoles.includes(r)}
                      onChange={(e) =>
                        setSelectedCreateRoles((prev) =>
                          e.target.checked ? [...prev, r] : prev.filter((x) => x !== r)
                        )
                      }
                    />
                    <span>{r}</span>
                  </label>
                ))}
              </div>
            </div>

            {batches.length > 0 && (
              <div>
                <span className="block text-xs font-semibold mb-1.5">Assign Initial Batches</span>
                <div className="flex flex-wrap gap-3 text-xs">
                  {batches.map((b) => (
                    <label key={b.id} className="inline-flex items-center gap-1.5">
                      <input
                        type="checkbox"
                        checked={selectedCreateBatchIds.includes(b.id)}
                        onChange={(e) =>
                          setSelectedCreateBatchIds((prev) =>
                            e.target.checked ? [...prev, b.id] : prev.filter((x) => x !== b.id)
                          )
                        }
                      />
                      <span>{b.name}</span>
                    </label>
                  ))}
                </div>
              </div>
            )}
          </div>

          <div className="flex justify-end gap-2">
            <button type="button" onClick={() => setShowCreateForm(false)} className="rounded-lg border border-[var(--tf-border-input)] px-3 py-2 text-xs font-semibold">
              Cancel
            </button>
            <button type="submit" className="rounded-lg bg-[var(--tf-blue-600)] px-4 py-2 text-sm font-semibold text-white">
              Create Account
            </button>
          </div>
        </form>
      )}

      {/* Granular Permission Override Drawer */}
      {editingPermissionsFor && catalog && (
        <section className="rounded-xl border border-[#93C5FD] bg-[var(--tf-blue-50)] p-6 space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div>
              <h2 className="text-base font-bold text-[var(--tf-navy-900)]">
                Roles & 9-Group Granular Permissions — {editingPermissionsFor.fullName}
              </h2>
              <p className="text-xs text-[var(--tf-text-secondary)]">
                Changes take effect immediately on the user&apos;s active session via live authority resolution.
              </p>
            </div>
            <div className="flex gap-2">
              <button
                type="button"
                onClick={() => setEditingPermissionsFor(null)}
                className="rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-1.5 text-xs font-semibold"
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={() => void handleSavePermissions()}
                className="rounded-lg bg-[var(--tf-blue-600)] px-4 py-1.5 text-xs font-semibold text-white hover:bg-[var(--tf-blue-700)]"
              >
                Save Access Policy
              </button>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-4 rounded-lg bg-white border border-[var(--tf-border-subtle)] p-3">
            <span className="text-xs font-bold uppercase text-[var(--tf-navy-800)]">Assigned Roles:</span>
            {catalog.roles.map((r) => (
              <label key={r.code} className="inline-flex items-center gap-2 text-sm font-medium">
                <input
                  type="checkbox"
                  checked={editRoles.includes(r.code)}
                  onChange={(e) =>
                    setEditRoles((prev) =>
                      e.target.checked ? [...prev, r.code] : prev.filter((x) => x !== r.code)
                    )
                  }
                />
                <span>{r.name} ({r.code})</span>
              </label>
            ))}
          </div>

          <div className="grid gap-3 md:grid-cols-3">
            {catalog.groups.map((grp) => (
              <div key={grp.group} className="rounded-lg border border-[var(--tf-border-subtle)] bg-white p-3 space-y-2">
                <div className="text-xs font-bold tracking-wider uppercase text-[var(--tf-navy-900)]">
                  {grp.group}
                </div>
                {grp.permissions.map((perm) => {
                  const inBaseline = baselineForEditor.has(perm.code);
                  const overrideState = editOverrides[perm.code] ?? 'DEFAULT';
                  return (
                    <div key={perm.code} className="border-t border-[var(--tf-border-subtle)] pt-2 text-xs space-y-1">
                      <div className="flex items-center justify-between gap-2">
                        <span className="font-mono font-semibold text-[var(--tf-text-primary)]">{perm.code}</span>
                        <select
                          aria-label={`Permission ${perm.code}`}
                          value={overrideState}
                          onChange={(e) =>
                            setEditOverrides((prev) => ({
                              ...prev,
                              [perm.code]: e.target.value as PermissionOverrideEffect | 'DEFAULT',
                            }))
                          }
                          className="rounded border border-[var(--tf-border-input)] bg-white px-1.5 py-0.5 text-[11px]"
                        >
                          <option value="DEFAULT">{inBaseline ? 'Role: Allowed' : 'Role: Denied'}</option>
                          {!inBaseline && <option value="GRANT">+ GRANT Override</option>}
                          {inBaseline && <option value="REVOKE">- REVOKE Override</option>}
                        </select>
                      </div>
                      <p className="text-[11px] text-[var(--tf-text-muted)]">{perm.description}</p>
                    </div>
                  );
                })}
              </div>
            ))}
          </div>
        </section>
      )}

      {/* Batch Assignment Drawer */}
      {assigningBatchesFor && (
        <section className="rounded-xl border border-[#93C5FD] bg-white p-5 space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 className="text-base font-bold text-[var(--tf-navy-900)]">
              Assign Active Batches — {assigningBatchesFor.fullName}
            </h2>
            <div className="flex gap-2">
              <button type="button" onClick={() => setAssigningBatchesFor(null)} className="rounded-lg border border-[var(--tf-border-input)] px-3 py-1.5 text-xs font-semibold">
                Cancel
              </button>
              <button type="button" onClick={() => void handleSaveBatches()} className="rounded-lg bg-[var(--tf-blue-600)] px-4 py-1.5 text-xs font-semibold text-white">
                Save Batch Assignments
              </button>
            </div>
          </div>
          <div className="grid gap-2 sm:grid-cols-2 lg:grid-cols-3">
            {batches.map((b) => (
              <label key={b.id} className="flex items-center gap-2 rounded-lg border border-[var(--tf-border-subtle)] p-3 text-sm">
                <input
                  type="checkbox"
                  checked={selectedBatchIds.includes(b.id)}
                  onChange={(e) =>
                    setSelectedBatchIds((prev) =>
                      e.target.checked ? [...prev, b.id] : prev.filter((x) => x !== b.id)
                    )
                  }
                />
                <span>
                  <strong className="block text-[var(--tf-text-primary)]">{b.name}</strong>
                  <span className="text-xs text-[var(--tf-text-secondary)]">
                    {b.grade} • Current tutor: {b.assignedTutor?.fullName || 'Unassigned'}
                  </span>
                </span>
              </label>
            ))}
            {batches.length === 0 && <p className="text-sm text-[var(--tf-text-muted)]">No active batches created yet.</p>}
          </div>
        </section>
      )}

      {/* Safe Disable / Reassignment Drawer */}
      {disablingTarget && (
        <section className="rounded-xl border border-[#FCA5A5] bg-[#FEF2F2] p-5 space-y-3">
          <div className="flex items-center gap-2 text-sm font-bold text-[#991B1B]">
            <ShieldAlert className="h-4 w-4" aria-hidden="true" />
            Disable Tutor Account — {disablingTarget.fullName}
          </div>
          <p className="text-xs text-[#7F1D1D]">
            Disabling immediately revokes all active login sessions and suspends workspace access. Currently assigned
            to <strong>{disablingTarget.assignedBatches.length}</strong> batch(es) with{' '}
            <strong>{disablingTarget.pendingSessionCount}</strong> pending future unmarked session(s). Past
            historical and attended sessions remain intact.
          </p>
          <div className="flex flex-wrap items-end gap-3">
            <div className="flex-1 min-w-[240px]">
              <label htmlFor="replace-tutor" className="block text-xs font-semibold text-[#7F1D1D]">
                Optional Replacement Tutor for Active Batches & Future Sessions
              </label>
              <select
                id="replace-tutor"
                value={replacementTutorId}
                onChange={(e) => setReplacementTutorId(e.target.value)}
                className="mt-1 w-full rounded-lg border border-[#FCA5A5] bg-white px-3 py-2 text-sm"
              >
                <option value="">Leave affected batches unassigned for now</option>
                {activeReplacementCandidates.map((cand) => (
                  <option key={cand.tutorProfileId} value={cand.tutorProfileId!}>
                    {cand.fullName} ({cand.email})
                  </option>
                ))}
              </select>
            </div>
            <button type="button" onClick={() => setDisablingTarget(null)} className="rounded-lg border border-[var(--tf-border-input)] bg-white px-3 py-2 text-xs font-semibold">
              Cancel
            </button>
            <button
              type="button"
              onClick={() => void handleConfirmDisable()}
              className="rounded-lg bg-[#DC2626] px-4 py-2 text-xs font-semibold text-white hover:bg-[#B91C1C]"
            >
              Confirm Disable & Reassign
            </button>
          </div>
        </section>
      )}

      {/* Centre Accounts List */}
      <div className="grid gap-4">
        {accounts.map((acct) => (
          <div key={acct.userId} className="rounded-xl border border-[var(--tf-border-subtle)] bg-white p-5 space-y-3">
            <div className="flex flex-wrap items-start justify-between gap-3">
              <div>
                <div className="flex flex-wrap items-center gap-2">
                  <h3 className="text-base font-bold text-[var(--tf-navy-900)]">{acct.fullName}</h3>
                  <StatusBadge tone={acct.userStatus === 'ACTIVE' && acct.membershipStatus === 'ACTIVE' ? 'present' : 'absent'}>
                    {acct.userStatus}
                  </StatusBadge>
                  {acct.owner && <StatusBadge tone="finalized">OWNER</StatusBadge>}
                  {acct.roles.map((r) => (
                    <span key={r} className="rounded bg-[var(--tf-blue-50)] px-2 py-0.5 text-xs font-semibold text-[var(--tf-navy-800)]">
                      {r}
                    </span>
                  ))}
                  {acct.permissionOverrides.length > 0 && (
                    <span className="rounded bg-[#FEF3C7] px-2 py-0.5 text-xs font-semibold text-[#92400E]">
                      {acct.permissionOverrides.length} Override(s)
                    </span>
                  )}
                </div>
                <p className="mt-1 text-xs text-[var(--tf-text-secondary)]">
                  {acct.email} {acct.phone ? `• ${acct.phone}` : ''} • Available Modes:{' '}
                  <span className="font-mono">{acct.availableModes.join(', ')}</span>
                </p>
              </div>

              <div className="flex flex-wrap gap-2">
                <button
                  type="button"
                  onClick={() => openProfileEditor(acct)}
                  className="inline-flex items-center gap-1 rounded-lg border border-[var(--tf-border-input)] px-2.5 py-1.5 text-xs font-semibold text-[var(--tf-text-primary)] hover:bg-[var(--tf-bg-subtle)]"
                >
                  <Edit3 className="h-3.5 w-3.5" aria-hidden="true" />
                  Edit Info
                </button>
                <button
                  type="button"
                  onClick={() => openPermissionEditor(acct)}
                  className="inline-flex items-center gap-1 rounded-lg border border-[var(--tf-border-input)] px-2.5 py-1.5 text-xs font-semibold text-[var(--tf-text-primary)] hover:bg-[var(--tf-bg-subtle)]"
                >
                  <KeyRound className="h-3.5 w-3.5" aria-hidden="true" />
                  Permissions
                </button>
                <button
                  type="button"
                  onClick={() => openBatchAssignment(acct)}
                  className="inline-flex items-center gap-1 rounded-lg border border-[var(--tf-border-input)] px-2.5 py-1.5 text-xs font-semibold text-[var(--tf-text-primary)] hover:bg-[var(--tf-bg-subtle)]"
                >
                  <Users className="h-3.5 w-3.5" aria-hidden="true" />
                  Batches ({acct.assignedBatches.length})
                </button>
                {acct.userStatus === 'ACTIVE' && acct.membershipStatus === 'ACTIVE' ? (
                  <button
                    type="button"
                    onClick={() => {
                      setDisablingTarget(acct);
                      setEditingPermissionsFor(null);
                      setAssigningBatchesFor(null);
                      setReplacementTutorId('');
                    }}
                    className="inline-flex items-center gap-1 rounded-lg border border-[#FCA5A5] px-2.5 py-1.5 text-xs font-semibold text-[#991B1B] hover:bg-[#FEF2F2]"
                  >
                    <UserX className="h-3.5 w-3.5" aria-hidden="true" />
                    Disable
                  </button>
                ) : (
                  <button
                    type="button"
                    onClick={() => void handleReactivate(acct)}
                    className="inline-flex items-center gap-1 rounded-lg border border-[#86EFAC] px-2.5 py-1.5 text-xs font-semibold text-[#166534] hover:bg-[#DCFCE7]"
                  >
                    <UserCheck className="h-3.5 w-3.5" aria-hidden="true" />
                    Reactivate
                  </button>
                )}
              </div>
            </div>

            {acct.assignedBatches.length > 0 && (
              <div className="flex flex-wrap gap-2 pt-1">
                {acct.assignedBatches.map((b) => (
                  <span
                    key={b.batchId}
                    className="rounded-md border border-[var(--tf-border-subtle)] bg-[var(--tf-bg-subtle)] px-2 py-0.5 text-xs text-[var(--tf-text-secondary)]"
                  >
                    {b.name} ({b.activeEnrollmentCount} students)
                  </span>
                ))}
              </div>
            )}
          </div>
        ))}
      </div>

      <Modal
        open={editingProfileFor !== null}
        onClose={() => setEditingProfileFor(null)}
        title={`Edit Staff Info — ${editingProfileFor?.fullName ?? ''}`}
      >
        <form onSubmit={handleSaveProfile} className="space-y-4">
          <div>
            <label htmlFor="edit-staff-name" className="block text-xs font-semibold">Full Name *</label>
            <input
              id="edit-staff-name"
              type="text"
              required
              value={editProfileName}
              onChange={(e) => setEditProfileName(e.target.value)}
              className="mt-1 w-full rounded-lg border border-[#E2E8F0] px-3 py-2 text-sm"
            />
          </div>
          <div>
            <label htmlFor="edit-staff-phone" className="block text-xs font-semibold">Phone</label>
            <input
              id="edit-staff-phone"
              type="tel"
              value={editProfilePhone}
              onChange={(e) => setEditProfilePhone(e.target.value)}
              className="mt-1 w-full rounded-lg border border-[#E2E8F0] px-3 py-2 text-sm"
            />
          </div>
          <div>
            <label htmlFor="edit-staff-subjects" className="block text-xs font-semibold">Subjects (comma-separated)</label>
            <input
              id="edit-staff-subjects"
              type="text"
              value={editProfileSubjects}
              onChange={(e) => setEditProfileSubjects(e.target.value)}
              placeholder="Mathematics, Physics"
              className="mt-1 w-full rounded-lg border border-[#E2E8F0] px-3 py-2 text-sm"
            />
          </div>
          <div className="flex justify-end gap-2 pt-2">
            <button
              type="button"
              onClick={() => setEditingProfileFor(null)}
              className="rounded-lg border border-[#E2E8F0] px-3 py-1.5 text-xs font-semibold"
            >
              Cancel
            </button>
            <button
              type="submit"
              className="rounded-lg bg-[#4F46E5] px-4 py-1.5 text-xs font-semibold text-white hover:bg-[#4338CA]"
            >
              Save Staff Info
            </button>
          </div>
        </form>
      </Modal>
    </div>
  );
}
