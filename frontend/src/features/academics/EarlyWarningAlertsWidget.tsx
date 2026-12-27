import React, { useCallback, useEffect, useState } from 'react';
import { AlertTriangle, CheckCircle2, Sliders } from 'lucide-react';
import { Button } from '../../components/ui/Button';
import { Modal } from '../../components/ui/Modal';
import { StatusBadge } from '../../shared/ui/StatusBadge';
import {
  type AlertConfigDto,
  type StudentAlertDto,
  fetchEarlyWarningAlerts,
  fetchEarlyWarningConfig,
  updateEarlyWarningConfig,
} from './earlyWarningApi';

export function EarlyWarningAlertsWidget({ isAdmin }: { isAdmin: boolean }) {
  const [alerts, setAlerts] = useState<StudentAlertDto[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [configOpen, setConfigOpen] = useState(false);
  const [config, setConfig] = useState<AlertConfigDto>({
    continuousAbsenceDays: 3,
    repeatedLateCount: 3,
    incompleteHomeworkCount: 3,
    marksDeclinePct: 15,
    lookbackDays: 30,
  });
  const [savingConfig, setSavingConfig] = useState(false);

  const loadAlerts = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const list = await fetchEarlyWarningAlerts();
      setAlerts(list);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to load early-warning rules.');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadAlerts();
  }, [loadAlerts]);

  const handleOpenConfig = async () => {
    try {
      const cfg = await fetchEarlyWarningConfig();
      setConfig(cfg);
    } catch {
      // Keep default state if unavailable
    }
    setConfigOpen(true);
  };

  const handleSaveConfig = async (e: React.FormEvent) => {
    e.preventDefault();
    setSavingConfig(true);
    try {
      const saved = await updateEarlyWarningConfig(config);
      setConfig(saved);
      setConfigOpen(false);
      await loadAlerts();
    } finally {
      setSavingConfig(false);
    }
  };

  return (
    <div className="rounded-xl border border-slate-200 bg-white p-5 space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <h2 className="text-base font-semibold text-slate-900">
            Rule-Based Early-Warning Alerts (Staff Only)
          </h2>
          <p className="text-xs text-slate-500">
            Factual attendance, homework, and exam trend notifications visible privately to Admin and authorised tutors.
          </p>
        </div>
        {isAdmin && (
          <Button
            variant="secondary"
            size="sm"
            leftIcon={<Sliders className="h-3.5 w-3.5" />}
            onClick={() => void handleOpenConfig()}
          >
            Configure Thresholds
          </Button>
        )}
      </div>

      {error && (
        <div className="rounded-lg border border-red-200 bg-red-50 p-3 text-xs text-red-700">
          {error}
        </div>
      )}

      {loading ? (
        <p className="text-xs text-slate-500">Evaluating attendance, homework, and exam rules…</p>
      ) : alerts.length === 0 ? (
        <div className="flex items-center gap-2 rounded-lg border border-emerald-200 bg-emerald-50 p-3 text-xs text-emerald-800">
          <CheckCircle2 className="h-4 w-4 shrink-0" />
          No threshold alerts triggered right now.
        </div>
      ) : (
        <div className="space-y-2.5">
          {alerts.map((a, idx) => (
            <div
              key={`${a.studentId}-${a.ruleType}-${idx}`}
              className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-amber-200 bg-amber-50/70 p-3"
            >
              <div className="flex items-start gap-2.5 text-xs">
                <AlertTriangle className="h-4 w-4 text-amber-600 shrink-0 mt-0.5" />
                <div>
                  <div className="font-semibold text-slate-900">
                    {a.studentName} <span className="font-mono text-slate-500">#{a.admissionNumber}</span>
                  </div>
                  <div className="text-slate-700">
                    <strong>{a.title}:</strong> {a.detail}
                  </div>
                </div>
              </div>
              <StatusBadge tone="late">
                {a.metricValue} / {a.thresholdValue} rule
              </StatusBadge>
            </div>
          ))}
        </div>
      )}

      <Modal
        open={configOpen}
        onClose={() => setConfigOpen(false)}
        title="Early-Warning Threshold Rules"
      >
        <form onSubmit={handleSaveConfig} className="space-y-3 text-xs">
          <div className="grid gap-3 sm:grid-cols-2">
            <div>
              <label className="block font-semibold mb-1">Continuous Absence (days)</label>
              <input
                type="number"
                min={1}
                value={config.continuousAbsenceDays}
                onChange={(e) => setConfig({ ...config, continuousAbsenceDays: Number(e.target.value) })}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 font-mono"
              />
            </div>
            <div>
              <label className="block font-semibold mb-1">Repeated Late Arrivals (count)</label>
              <input
                type="number"
                min={1}
                value={config.repeatedLateCount}
                onChange={(e) => setConfig({ ...config, repeatedLateCount: Number(e.target.value) })}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 font-mono"
              />
            </div>
            <div>
              <label className="block font-semibold mb-1">Incomplete Homework (count)</label>
              <input
                type="number"
                min={1}
                value={config.incompleteHomeworkCount}
                onChange={(e) => setConfig({ ...config, incompleteHomeworkCount: Number(e.target.value) })}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 font-mono"
              />
            </div>
            <div>
              <label className="block font-semibold mb-1">Comparable Marks Drop (%)</label>
              <input
                type="number"
                min={1}
                max={90}
                value={config.marksDeclinePct}
                onChange={(e) => setConfig({ ...config, marksDeclinePct: Number(e.target.value) })}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 font-mono"
              />
            </div>
          </div>
          <div className="flex justify-end gap-2 pt-2">
            <Button variant="secondary" size="sm" onClick={() => setConfigOpen(false)}>
              Cancel
            </Button>
            <Button type="submit" variant="primary" size="sm" loading={savingConfig}>
              Save Rules
            </Button>
          </div>
        </form>
      </Modal>
    </div>
  );
}
