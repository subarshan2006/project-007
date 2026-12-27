import React, { useCallback, useEffect, useState } from 'react';
import { BarChart3, Plus, Trash2, Users } from 'lucide-react';
import { BarChartCard } from '../../components/charts/DashboardCharts';
import { Button } from '../../components/ui/Button';
import { StatusBadge } from '../../shared/ui/StatusBadge';
import {
  type BusinessAnalyticsDto,
  type ExpenseDto,
  type StaffActivityRowDto,
  createExpense,
  deleteExpense,
  fetchBusinessAnalytics,
  fetchExpenses,
  fetchStaffActivity,
} from './analyticsApi';

export function BusinessAndStaffAnalyticsView({ isAdmin }: { isAdmin: boolean }) {
  const [tab, setTab] = useState<'business' | 'staff'>(isAdmin ? 'business' : 'staff');
  const [fromDate, setFromDate] = useState(() => {
    const d = new Date();
    return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-01`;
  });
  const [toDate, setToDate] = useState(() => new Date().toISOString().slice(0, 10));

  const [business, setBusiness] = useState<BusinessAnalyticsDto | null>(null);
  const [expenses, setExpenses] = useState<ExpenseDto[]>([]);
  const [staffRows, setStaffRows] = useState<StaffActivityRowDto[]>([]);
  const [loading, setLoading] = useState(true);

  const [expCategory, setExpCategory] = useState('SALARY');
  const [expTitle, setExpTitle] = useState('');
  const [expAmount, setExpAmount] = useState('');
  const [expDate, setExpDate] = useState(() => new Date().toISOString().slice(0, 10));
  const [saving, setSaving] = useState(false);

  const loadData = useCallback(async () => {
    setLoading(true);
    try {
      const staff = await fetchStaffActivity(fromDate, toDate);
      setStaffRows(staff);
      if (isAdmin) {
        const [biz, exp] = await Promise.all([
          fetchBusinessAnalytics(fromDate, toDate),
          fetchExpenses(fromDate, toDate),
        ]);
        setBusiness(biz);
        setExpenses(exp);
      }
    } finally {
      setLoading(false);
    }
  }, [fromDate, toDate, isAdmin]);

  useEffect(() => {
    void loadData();
  }, [loadData]);

  const handleLogExpense = async (e: React.FormEvent) => {
    e.preventDefault();
    setSaving(true);
    try {
      await createExpense({
        category: expCategory,
        title: expTitle,
        amount: Number(expAmount),
        expenseDate: expDate,
      });
      setExpTitle('');
      setExpAmount('');
      await loadData();
    } finally {
      setSaving(false);
    }
  };

  const handleDeleteExpense = async (id: string) => {
    setSaving(true);
    try {
      await deleteExpense(id);
      await loadData();
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold text-[#0F172A]">
            {isAdmin ? 'Business Analytics & Staff Activity' : 'Staff Activity'}
          </h1>
          <p className="text-sm text-[#64748B]">
            Real-time tutor teaching metrics, salaries, operational expenses, and centre P&amp;L.
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <input
            type="date"
            aria-label="Analytics from date"
            value={fromDate}
            onChange={(e) => setFromDate(e.target.value)}
            className="rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 font-mono text-xs"
          />
          <span className="text-xs text-slate-400">to</span>
          <input
            type="date"
            aria-label="Analytics to date"
            value={toDate}
            onChange={(e) => setToDate(e.target.value)}
            className="rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 font-mono text-xs"
          />
        </div>
      </div>

      {isAdmin && (
        <div className="flex gap-2 border-b border-slate-200 pb-2">
          <button
            type="button"
            onClick={() => setTab('business')}
            className={`inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 text-xs font-semibold ${
              tab === 'business' ? 'bg-indigo-600 text-white' : 'bg-white border border-slate-300 text-slate-700'
            }`}
          >
            <BarChart3 className="h-3.5 w-3.5" />
            Business P&amp;L &amp; Expenses
          </button>
          <button
            type="button"
            onClick={() => setTab('staff')}
            className={`inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 text-xs font-semibold ${
              tab === 'staff' ? 'bg-indigo-600 text-white' : 'bg-white border border-slate-300 text-slate-700'
            }`}
          >
            <Users className="h-3.5 w-3.5" />
            Staff Activity
          </button>
        </div>
      )}

      {tab === 'business' && isAdmin && business && (
        <div className="space-y-5">
          <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
            <div className="rounded-xl border border-slate-200 bg-white p-4">
              <div className="text-xs text-slate-500">Collected Revenue</div>
              <div className="mt-1 text-xl font-bold text-emerald-600">
                {business.currencyCode} {business.collectedRevenue.toFixed(2)}
              </div>
              <div className="text-[11px] text-slate-400">
                Expected: {business.currencyCode} {business.expectedRevenue.toFixed(2)}
              </div>
            </div>
            <div className="rounded-xl border border-slate-200 bg-white p-4">
              <div className="text-xs text-slate-500">Staff Salaries</div>
              <div className="mt-1 text-xl font-bold text-slate-900">
                {business.currencyCode} {business.staffSalaries.toFixed(2)}
              </div>
              <div className="text-[11px] text-slate-400">
                Ops Expenses: {business.currencyCode} {business.operationalExpenses.toFixed(2)}
              </div>
            </div>
            <div className="rounded-xl border border-slate-200 bg-white p-4">
              <div className="text-xs text-slate-500">Operating Profit</div>
              <div className={`mt-1 text-xl font-bold ${business.operatingProfit >= 0 ? 'text-indigo-600' : 'text-red-600'}`}>
                {business.currencyCode} {business.operatingProfit.toFixed(2)}
              </div>
              <div className="text-[11px] text-slate-400">
                Outstanding: {business.currencyCode} {business.outstandingFees.toFixed(2)}
              </div>
            </div>
            <div className="rounded-xl border border-slate-200 bg-white p-4">
              <div className="text-xs text-slate-500">Students (Active / Admissions)</div>
              <div className="mt-1 text-xl font-bold text-slate-900">
                {business.activeStudents} <span className="text-sm font-normal text-slate-500">/ {business.totalStudents}</span>
              </div>
              <div className="text-[11px] text-slate-400">
                +{business.admissionsInRange} joined • {business.withdrawalsInRange} inactive/archived
              </div>
            </div>
          </div>

          {business.monthlyTrends.length > 0 && (
            <BarChartCard
              title="Monthly Income vs Operating Profit"
              subtitle="Last 6 months from collected payments & expenses"
              data={business.monthlyTrends.map((t) => ({
                label: t.month,
                primary: t.collectedRevenue,
                secondary: t.staffSalaries + t.operationalExpenses,
              }))}
              primaryLabel="Collected"
              secondaryLabel="Expenses & Salaries"
            />
          )}

          {/* Expenses & Salaries Entry */}
          <div className="grid gap-5 lg:grid-cols-12">
            <form onSubmit={handleLogExpense} className="lg:col-span-4 rounded-xl border border-slate-200 bg-white p-4 space-y-3 text-xs">
              <h3 className="text-sm font-semibold text-slate-900">Log Salary or Expense</h3>
              <select
                value={expCategory}
                onChange={(e) => setExpCategory(e.target.value)}
                className="w-full rounded border border-slate-300 px-2.5 py-1.5"
              >
                <option value="SALARY">Staff Salary</option>
                <option value="RENT">Rent</option>
                <option value="UTILITIES">Electricity / Water / Internet</option>
                <option value="MATERIALS">Study Materials / Printing</option>
                <option value="MAINTENANCE">Maintenance</option>
                <option value="OTHER">Other Expense</option>
              </select>
              <input
                type="text"
                required
                value={expTitle}
                onChange={(e) => setExpTitle(e.target.value)}
                placeholder="Description (e.g., Dec Tutor Salary)"
                className="w-full rounded border border-slate-300 px-2.5 py-1.5"
              />
              <div className="grid grid-cols-2 gap-2">
                <input
                  type="number"
                  required
                  min="0"
                  step="0.01"
                  value={expAmount}
                  onChange={(e) => setExpAmount(e.target.value)}
                  placeholder="Amount"
                  className="rounded border border-slate-300 px-2.5 py-1.5 font-mono"
                />
                <input
                  type="date"
                  required
                  value={expDate}
                  onChange={(e) => setExpDate(e.target.value)}
                  className="rounded border border-slate-300 px-2.5 py-1.5 font-mono"
                />
              </div>
              <Button type="submit" variant="primary" size="sm" loading={saving} leftIcon={<Plus className="h-3.5 w-3.5" />}>
                Save Expense Entry
              </Button>
            </form>

            <div className="lg:col-span-8 rounded-xl border border-slate-200 bg-white p-4 space-y-2">
              <h3 className="text-sm font-semibold text-slate-900">Salaries &amp; Expense Ledger ({expenses.length})</h3>
              {expenses.length === 0 ? (
                <p className="text-xs text-slate-500">No expenses recorded in this date range.</p>
              ) : (
                <div className="space-y-2">
                  {expenses.map((ex) => (
                    <div key={ex.id} className="flex items-center justify-between gap-2 rounded-lg border border-slate-200 bg-slate-50 px-3 py-2 text-xs">
                      <div>
                        <StatusBadge tone="neutral">{ex.category}</StatusBadge>
                        <strong className="ml-2 text-slate-900">{ex.title}</strong>
                        <span className="ml-2 font-mono text-slate-500">{ex.expenseDate}</span>
                      </div>
                      <div className="flex items-center gap-2">
                        <span className="font-mono font-bold text-slate-900">
                          {business.currencyCode} {ex.amount.toFixed(2)}
                        </span>
                        <button
                          type="button"
                          onClick={() => void handleDeleteExpense(ex.id)}
                          className="text-red-600 hover:text-red-700"
                          aria-label={`Delete ${ex.title}`}
                        >
                          <Trash2 className="h-3.5 w-3.5" />
                        </button>
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </div>
          </div>
        </div>
      )}

      {tab === 'staff' && (
        <div className="rounded-xl border border-slate-200 bg-white overflow-x-auto">
          {loading ? (
            <div className="p-6 text-xs text-slate-500">Loading staff activity metrics…</div>
          ) : (
            <table className="w-full text-left text-xs">
              <thead className="bg-slate-50 text-slate-600 border-b border-slate-200">
                <tr>
                  <th className="px-4 py-3 font-semibold">Tutor</th>
                  <th className="px-4 py-3 font-semibold">Batches</th>
                  <th className="px-4 py-3 font-semibold">Classes</th>
                  <th className="px-4 py-3 font-semibold">Attendance</th>
                  <th className="px-4 py-3 font-semibold">Daily Study</th>
                  <th className="px-4 py-3 font-semibold">Pending Att</th>
                  <th className="px-4 py-3 font-semibold">Tests</th>
                  <th className="px-4 py-3 font-semibold">Syllabus %</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-200">
                {staffRows.map((row) => (
                  <tr key={row.tutorProfileId} className="hover:bg-slate-50">
                    <td className="px-4 py-3 font-semibold text-slate-900">{row.fullName}</td>
                    <td className="px-4 py-3 font-mono">{row.assignedBatches}</td>
                    <td className="px-4 py-3 font-mono">{row.classesConducted}</td>
                    <td className="px-4 py-3 font-mono">{row.attendanceSubmitted}</td>
                    <td className="px-4 py-3 font-mono">{row.dailyStudySubmitted}</td>
                    <td className="px-4 py-3 font-mono text-amber-600">{row.pendingSubmissions}</td>
                    <td className="px-4 py-3 font-mono">{row.testsManaged}</td>
                    <td className="px-4 py-3 font-mono text-indigo-600">{row.averageSyllabusPct}%</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      )}
    </div>
  );
}
