import { useCallback, useEffect, useState } from 'react';
import {
  Activity,
  Check,
  RefreshCw,
  ShieldAlert,
  ShieldCheck,
  SlidersHorizontal,
  X,
} from 'lucide-react';
import { api, extractApiError } from '../lib/api';
import { formatInr, formatIst } from '../lib/format';
import { StatusBadge } from '../components/StatusBadge';
import { TransactionDetailModal } from '../components/TransactionDetailModal';

export function AdminDashboard() {
  const [tab, setTab] = useState('reconciliation');
  const [summary, setSummary] = useState(null);
  const [runs, setRuns] = useState([]);
  const [alerts, setAlerts] = useState([]);
  const [fraudRules, setFraudRules] = useState([]);
  const [transactions, setTransactions] = useState([]);
  const [wallets, setWallets] = useState([]);
  const [users, setUsers] = useState([]);
  const [auditLogs, setAuditLogs] = useState([]);
  const [banner, setBanner] = useState(null);
  const [selectedRef, setSelectedRef] = useState(null);

  const [merchantCode, setMerchantCode] = useState('');
  const [merchantReason, setMerchantReason] = useState('KYC verified');
  const [walletAction, setWalletAction] = useState({ code: '', reason: '' });
  const [ruleDrafts, setRuleDrafts] = useState({});
  const [savingRule, setSavingRule] = useState('');

  const loadAll = useCallback(async () => {
    try {
      const [s, r, a, fr, tx, w, u, l] = await Promise.all([
        api.get('/admin/reports/summary'),
        api.get('/admin/reconciliation/runs?limit=10'),
        api.get('/admin/fraud/alerts'),
        api.get('/admin/fraud/rules'),
        api.get('/admin/transactions?limit=50'),
        api.get('/admin/wallets?limit=50'),
        api.get('/admin/users?limit=50'),
        api.get('/admin/audit-logs?limit=30'),
      ]);
      setSummary(s.data);
      setRuns(r.data || []);
      setAlerts(a.data || []);
      const rules = fr.data || [];
      setFraudRules(rules);
      const drafts = {};
      for (const rule of rules) {
        drafts[rule.ruleCode] = {
          thresholdAmount: rule.thresholdAmount ?? '',
          thresholdCount: rule.thresholdCount ?? '',
          windowMinutes: rule.windowMinutes ?? '',
          enabled: Boolean(rule.enabled),
        };
      }
      setRuleDrafts(drafts);
      setTransactions(tx.data || []);
      setWallets(w.data || []);
      setUsers(u.data || []);
      setAuditLogs(l.data || []);
    } catch (err) {
      setBanner({ kind: 'err', text: extractApiError(err) });
    }
  }, []);

  useEffect(() => {
    loadAll();
  }, [loadAll]);

  const runReconciliation = async () => {
    setBanner(null);
    try {
      const res = await api.post('/admin/reconciliation/run');
      setBanner({
        kind: res.data.status === 'MATCHED' ? 'ok' : 'err',
        text: `Reconciliation ${res.data.status}: ${res.data.walletsChecked} wallets checked, ${res.data.discrepanciesFound} discrepancies.`,
      });
      await loadAll();
    } catch (err) {
      setBanner({ kind: 'err', text: extractApiError(err) });
    }
  };

  const resolveAlert = async (alertId, decision) => {
    try {
      await api.post(`/admin/fraud/alerts/${alertId}/${decision}`, {
        reason: `Admin ${decision} via console`,
      });
      setBanner({ kind: 'ok', text: `Fraud alert ${decision}d.` });
      await loadAll();
    } catch (err) {
      setBanner({ kind: 'err', text: extractApiError(err) });
    }
  };

  const handleSaveRule = async (ruleCode) => {
    const draft = ruleDrafts[ruleCode];
    if (!draft) return;
    setBanner(null);
    setSavingRule(ruleCode);
    try {
      const payload = { enabled: Boolean(draft.enabled) };
      if (draft.thresholdAmount !== '' && draft.thresholdAmount !== null) {
        payload.thresholdAmount = Number(draft.thresholdAmount);
      }
      if (draft.thresholdCount !== '' && draft.thresholdCount !== null) {
        payload.thresholdCount = Number(draft.thresholdCount);
      }
      if (draft.windowMinutes !== '' && draft.windowMinutes !== null) {
        payload.windowMinutes = Number(draft.windowMinutes);
      }
      await api.patch(`/admin/fraud/rules/${encodeURIComponent(ruleCode)}`, payload);
      setBanner({ kind: 'ok', text: `Updated fraud rule ${ruleCode}.` });
      await loadAll();
    } catch (err) {
      setBanner({ kind: 'err', text: extractApiError(err) });
    } finally {
      setSavingRule('');
    }
  };

  const handleMerchant = async (action) => {
    try {
      await api.post(`/admin/merchants/${merchantCode.trim().toUpperCase()}/${action}`, {
        reason: merchantReason,
      });
      setBanner({ kind: 'ok', text: `Merchant ${merchantCode} ${action}d.` });
      setMerchantCode('');
      await loadAll();
    } catch (err) {
      setBanner({ kind: 'err', text: extractApiError(err) });
    }
  };

  const handleWalletToggle = async (action) => {
    try {
      const code = walletAction.code.trim().toUpperCase();
      if (action === 'freeze') {
        await api.post(`/admin/wallets/${code}/freeze`, {
          reason: walletAction.reason || 'Admin review',
        });
      } else {
        await api.post(`/admin/wallets/${code}/unfreeze`);
      }
      setBanner({ kind: 'ok', text: `Wallet ${code} ${action}d.` });
      setWalletAction({ code: '', reason: '' });
      await loadAll();
    } catch (err) {
      setBanner({ kind: 'err', text: extractApiError(err) });
    }
  };

  const kpis = summary
    ? [
        { label: 'Total Users', value: summary.totalUsers },
        { label: 'Success Rate', value: `${summary.successRatePercent}%` },
        { label: 'Success Volume', value: formatInr(summary.totalSuccessVolumeInr) },
        { label: 'Open Fraud Alerts', value: summary.openFraudAlerts },
      ]
    : [];

  return (
    <div className="space-y-6">
      {banner && (
        <div
          className={`rounded-xl border px-4 py-3 text-sm ${
            banner.kind === 'ok'
              ? 'border-emerald-200 bg-emerald-50 text-emerald-800'
              : 'border-rose-200 bg-rose-50 text-rose-700'
          }`}
        >
          {banner.text}
        </div>
      )}

      <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
        {kpis.map((k) => (
          <div key={k.label} className="lx-card p-5">
            <p className="text-xs font-semibold uppercase tracking-wider text-slate-500">{k.label}</p>
            <p className="mt-2 text-2xl font-bold text-slate-900">{k.value}</p>
          </div>
        ))}
      </div>

      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap gap-2">
          {[
            ['reconciliation', 'Reconciliation'],
            ['transactions', `Transactions (${transactions.length})`],
            ['fraud', `Fraud Alerts (${alerts.length})`],
            ['rules', 'Fraud Rules'],
            ['controls', 'Wallets & Merchants'],
            ['audit', 'Users & Audit Logs'],
          ].map(([id, label]) => (
            <button
              key={id}
              onClick={() => setTab(id)}
              className={`rounded-xl px-3.5 py-2 text-sm font-medium transition ${
                tab === id
                  ? 'bg-blue-600 text-white shadow-sm'
                  : 'bg-white text-slate-600 ring-1 ring-slate-200 hover:bg-slate-50 hover:text-slate-900'
              }`}
            >
              {label}
            </button>
          ))}
        </div>
        <button onClick={loadAll} className="lx-btn-secondary !py-2 text-xs">
          <RefreshCw className="h-3.5 w-3.5" /> Refresh
        </button>
      </div>

      {tab === 'reconciliation' && (
        <div className="lx-card p-6">
          <div className="mb-4 flex items-center justify-between">
            <h2 className="inline-flex items-center gap-2 text-lg font-semibold text-slate-900">
              <ShieldCheck className="h-5 w-5 text-blue-600" /> Ledger Reconciliation Runs
            </h2>
            <button onClick={runReconciliation} className="lx-btn-primary text-xs">
              Run Reconciliation Now
            </button>
          </div>
          <div className="overflow-x-auto">
            <table className="w-full text-left text-sm">
              <thead className="border-b border-slate-200 text-xs uppercase text-slate-500">
                <tr>
                  <th className="py-2 pr-3">Status</th>
                  <th className="py-2 pr-3">Wallets</th>
                  <th className="py-2 pr-3">Debits</th>
                  <th className="py-2 pr-3">Credits</th>
                  <th className="py-2 pr-3">Discrepancies</th>
                  <th className="py-2">Started (IST)</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {runs.map((r) => (
                  <tr key={r.id} className="hover:bg-slate-50">
                    <td className="py-2.5 pr-3">
                      <StatusBadge status={r.status} />
                    </td>
                    <td className="py-2.5 pr-3 text-slate-700">{r.walletsChecked}</td>
                    <td className="py-2.5 pr-3 font-medium text-slate-900">
                      {formatInr(r.globalDebitTotal)}
                    </td>
                    <td className="py-2.5 pr-3 font-medium text-slate-900">
                      {formatInr(r.globalCreditTotal)}
                    </td>
                    <td className="py-2.5 pr-3 text-slate-700">{r.discrepanciesFound}</td>
                    <td className="py-2.5 text-xs text-slate-500">{formatIst(r.startedAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {tab === 'transactions' && (
        <div className="lx-card p-6">
          <div className="mb-4">
            <h2 className="inline-flex items-center gap-2 text-lg font-semibold text-slate-900">
              <Activity className="h-5 w-5 text-blue-600" /> Platform Transaction Monitor
            </h2>
            <p className="mt-1 text-xs text-slate-500">
              Click any transaction to inspect its immutable double-entry ledger lines or execute a full compensating reversal.
            </p>
          </div>
          <div className="overflow-x-auto">
            <table className="w-full text-left text-sm">
              <thead className="border-b border-slate-200 text-xs uppercase text-slate-500">
                <tr>
                  <th className="py-2 pr-3">Reference</th>
                  <th className="py-2 pr-3">Type</th>
                  <th className="py-2 pr-3">Source</th>
                  <th className="py-2 pr-3">Target</th>
                  <th className="py-2 pr-3">Amount</th>
                  <th className="py-2 pr-3">Status</th>
                  <th className="py-2">Date (IST)</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {transactions.length === 0 ? (
                  <tr>
                    <td colSpan={7} className="py-8 text-center text-slate-400">
                      No transactions recorded yet.
                    </td>
                  </tr>
                ) : (
                  transactions.map((tx) => (
                    <tr
                      key={tx.reference}
                      onClick={() => setSelectedRef(tx.reference)}
                      className="cursor-pointer hover:bg-blue-50/50"
                      title="Inspect receipt & ledger entries"
                    >
                      <td className="py-2.5 pr-3 font-mono text-xs font-medium text-blue-700">
                        {tx.reference}
                      </td>
                      <td className="py-2.5 pr-3 text-xs text-slate-600">
                        {tx.type.replaceAll('_', ' ')}
                      </td>
                      <td className="py-2.5 pr-3 font-mono text-[11px] text-slate-500">
                        {tx.sourceWalletCode || 'SYSTEM'}
                      </td>
                      <td className="py-2.5 pr-3 font-mono text-[11px] text-slate-500">
                        {tx.targetWalletCode || 'SYSTEM'}
                      </td>
                      <td className="py-2.5 pr-3 font-semibold text-slate-900">
                        {formatInr(tx.amount)}
                      </td>
                      <td className="py-2.5 pr-3">
                        <StatusBadge status={tx.status} />
                      </td>
                      <td className="py-2.5 text-xs text-slate-500">{formatIst(tx.createdAt)}</td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {tab === 'fraud' && (
        <div className="lx-card p-6">
          <h2 className="mb-4 inline-flex items-center gap-2 text-lg font-semibold text-slate-900">
            <ShieldAlert className="h-5 w-5 text-amber-600" /> Pending Fraud Review Queue
          </h2>
          {alerts.length === 0 ? (
            <p className="py-6 text-center text-sm text-slate-400">
              No flagged transactions waiting for review.
            </p>
          ) : (
            <div className="space-y-3">
              {alerts.map((a) => (
                <div
                  key={a.id}
                  className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-amber-200 bg-amber-50/70 p-4"
                >
                  <div>
                    <button
                      type="button"
                      onClick={() => setSelectedRef(a.transactionReference)}
                      className="font-mono text-sm font-medium text-blue-700 hover:underline"
                    >
                      {a.transactionReference}
                    </button>
                    <p className="text-xs text-slate-600">
                      Rule: {a.ruleCode} · Severity: {a.severity} · {formatIst(a.createdAt)}
                    </p>
                  </div>
                  <div className="flex gap-2">
                    <button
                      onClick={() => resolveAlert(a.id, 'approve')}
                      className="lx-btn-primary !py-1.5 text-xs"
                    >
                      <Check className="h-3.5 w-3.5" /> Approve
                    </button>
                    <button
                      onClick={() => resolveAlert(a.id, 'reject')}
                      className="lx-btn-secondary !border-rose-300 !py-1.5 text-xs !text-rose-700 hover:!bg-rose-50"
                    >
                      <X className="h-3.5 w-3.5" /> Reject
                    </button>
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>
      )}

      {tab === 'rules' && (
        <div className="lx-card p-6">
          <div className="mb-4">
            <h2 className="inline-flex items-center gap-2 text-lg font-semibold text-slate-900">
              <SlidersHorizontal className="h-5 w-5 text-blue-600" /> Configurable Fraud Detection Rules
            </h2>
            <p className="mt-1 text-xs text-slate-500">
              Adjust thresholds or toggle rules live. All changes are recorded in immutable audit logs.
            </p>
          </div>
          <div className="space-y-3">
            {fraudRules.map((rule) => {
              const draft = ruleDrafts[rule.ruleCode] || {};
              const updateDraft = (field, value) =>
                setRuleDrafts((prev) => ({
                  ...prev,
                  [rule.ruleCode]: { ...prev[rule.ruleCode], [field]: value },
                }));
              return (
                <div
                  key={rule.ruleCode}
                  className="grid gap-3 rounded-xl border border-slate-200 bg-slate-50/70 p-4 lg:grid-cols-6 lg:items-end"
                >
                  <div className="lg:col-span-2">
                    <p className="font-mono text-sm font-bold text-slate-900">{rule.ruleCode}</p>
                    <p className="text-xs text-slate-500">
                      {rule.ruleType} · Action: <span className="font-semibold">{rule.action}</span>
                    </p>
                    <label className="mt-2 inline-flex cursor-pointer items-center gap-2 text-xs font-medium text-slate-700">
                      <input
                        type="checkbox"
                        checked={Boolean(draft.enabled)}
                        onChange={(e) => updateDraft('enabled', e.target.checked)}
                        className="h-4 w-4 rounded border-slate-300 text-blue-600 focus:ring-blue-500"
                      />
                      Enabled
                    </label>
                  </div>

                  <div>
                    <label className="lx-label !text-[10px]">Amount (INR)</label>
                    <input
                      type="number"
                      step="0.01"
                      min="0.01"
                      disabled={rule.thresholdAmount === null && draft.thresholdAmount === ''}
                      value={draft.thresholdAmount ?? ''}
                      onChange={(e) => updateDraft('thresholdAmount', e.target.value)}
                      placeholder="—"
                      className="lx-input !py-2 text-xs"
                    />
                  </div>
                  <div>
                    <label className="lx-label !text-[10px]">Max Count</label>
                    <input
                      type="number"
                      min="1"
                      disabled={rule.thresholdCount === null && draft.thresholdCount === ''}
                      value={draft.thresholdCount ?? ''}
                      onChange={(e) => updateDraft('thresholdCount', e.target.value)}
                      placeholder="—"
                      className="lx-input !py-2 text-xs"
                    />
                  </div>
                  <div>
                    <label className="lx-label !text-[10px]">Window (min)</label>
                    <input
                      type="number"
                      min="1"
                      disabled={rule.windowMinutes === null && draft.windowMinutes === ''}
                      value={draft.windowMinutes ?? ''}
                      onChange={(e) => updateDraft('windowMinutes', e.target.value)}
                      placeholder="—"
                      className="lx-input !py-2 text-xs"
                    />
                  </div>
                  <div>
                    <button
                      type="button"
                      disabled={savingRule === rule.ruleCode}
                      onClick={() => handleSaveRule(rule.ruleCode)}
                      className="lx-btn-primary w-full !py-2 text-xs"
                    >
                      {savingRule === rule.ruleCode ? 'Saving...' : 'Save Rule'}
                    </button>
                  </div>
                </div>
              );
            })}
          </div>
        </div>
      )}

      {tab === 'controls' && (
        <div className="space-y-6">
          <div className="grid gap-6 md:grid-cols-2">
            <div className="lx-card space-y-3 p-6">
              <h3 className="font-semibold text-slate-900">Approve / Suspend Merchant</h3>
              <input
                value={merchantCode}
                onChange={(e) => setMerchantCode(e.target.value)}
                placeholder="LDX-M-..."
                className="lx-input font-mono"
              />
              <input
                value={merchantReason}
                onChange={(e) => setMerchantReason(e.target.value)}
                placeholder="Reason"
                className="lx-input"
              />
              <div className="flex gap-2">
                <button onClick={() => handleMerchant('approve')} className="lx-btn-primary text-xs">
                  Approve
                </button>
                <button
                  onClick={() => handleMerchant('suspend')}
                  className="lx-btn-secondary text-xs"
                >
                  Suspend
                </button>
              </div>
            </div>
            <div className="lx-card space-y-3 p-6">
              <h3 className="font-semibold text-slate-900">Freeze / Unfreeze Wallet</h3>
              <input
                value={walletAction.code}
                onChange={(e) => setWalletAction((p) => ({ ...p, code: e.target.value }))}
                placeholder="LDX-W-..."
                className="lx-input font-mono"
              />
              <input
                value={walletAction.reason}
                onChange={(e) => setWalletAction((p) => ({ ...p, reason: e.target.value }))}
                placeholder="Mandatory freeze reason"
                className="lx-input"
              />
              <div className="flex gap-2">
                <button
                  onClick={() => handleWalletToggle('freeze')}
                  className="lx-btn-secondary !border-rose-300 text-xs !text-rose-700 hover:!bg-rose-50"
                >
                  Freeze
                </button>
                <button
                  onClick={() => handleWalletToggle('unfreeze')}
                  className="lx-btn-primary text-xs"
                >
                  Unfreeze
                </button>
              </div>
            </div>
          </div>

          <div className="lx-card p-6">
            <h3 className="mb-3 font-semibold text-slate-900">
              Wallets (Read-Only Balances — Zero Direct Edit Allowed)
            </h3>
            <div className="overflow-x-auto">
              <table className="w-full text-left text-sm">
                <thead className="border-b border-slate-200 text-xs uppercase text-slate-500">
                  <tr>
                    <th className="py-2 pr-3">Wallet Code</th>
                    <th className="py-2 pr-3">Balance</th>
                    <th className="py-2 pr-3">Status</th>
                    <th className="py-2">Updated (IST)</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {wallets.map((w) => (
                    <tr key={w.walletCode} className="hover:bg-slate-50">
                      <td className="py-2 pr-3 font-mono text-xs text-slate-700">{w.walletCode}</td>
                      <td className="py-2 pr-3 font-semibold text-slate-900">
                        {formatInr(w.balance)}
                      </td>
                      <td className="py-2 pr-3">
                        <StatusBadge status={w.status} />
                      </td>
                      <td className="py-2 text-xs text-slate-500">{formatIst(w.updatedAt)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
        </div>
      )}

      {tab === 'audit' && (
        <div className="grid gap-6 lg:grid-cols-2">
          <div className="lx-card p-6">
            <h3 className="mb-3 font-semibold text-slate-900">Registered Users</h3>
            <div className="max-h-80 space-y-2 overflow-y-auto">
              {users.map((u) => (
                <div
                  key={u.userId}
                  className="flex items-center justify-between rounded-xl border border-slate-200 bg-slate-50 px-3 py-2 text-xs"
                >
                  <div>
                    <p className="font-semibold text-slate-900">{u.fullName}</p>
                    <p className="text-slate-500">{u.email}</p>
                  </div>
                  <StatusBadge status={u.role} />
                </div>
              ))}
            </div>
          </div>

          <div className="lx-card p-6">
            <h3 className="mb-3 font-semibold text-slate-900">Immutable Audit Logs</h3>
            <div className="max-h-80 space-y-2 overflow-y-auto">
              {auditLogs.map((l) => (
                <div
                  key={l.id}
                  className="rounded-xl border border-slate-200 bg-slate-50 px-3 py-2 text-xs"
                >
                  <p className="font-mono font-semibold text-blue-700">{l.action}</p>
                  <p className="text-slate-700">
                    {l.targetType} · {l.reason || '—'}
                  </p>
                  <p className="text-[10px] text-slate-400">{formatIst(l.createdAt)}</p>
                </div>
              ))}
            </div>
          </div>
        </div>
      )}

      <TransactionDetailModal
        reference={selectedRef}
        isAdmin={true}
        onClose={() => setSelectedRef(null)}
        onReversed={loadAll}
      />
    </div>
  );
}
