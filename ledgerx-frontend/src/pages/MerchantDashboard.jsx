import { useCallback, useEffect, useState } from 'react';
import {
  ArrowUpRight,
  Bell,
  CheckCheck,
  Copy,
  Download,
  QrCode,
  RefreshCw,
  RotateCcw,
  Store,
  XCircle,
} from 'lucide-react';
import { api, extractApiError, newIdempotencyKey } from '../lib/api';
import { formatInr, formatIst, getSignedAmountDisplay, getTransactionHeadline } from '../lib/format';
import { StatusBadge } from '../components/StatusBadge';
import { TransactionDetailModal } from '../components/TransactionDetailModal';

export function MerchantDashboard() {
  const [wallet, setWallet] = useState(null);
  const [profile, setProfile] = useState(null);
  const [requests, setRequests] = useState([]);
  const [transactions, setTransactions] = useState([]);
  const [notifications, setNotifications] = useState([]);
  const [unreadCount, setUnreadCount] = useState(0);
  const [selectedRef, setSelectedRef] = useState(null);
  const [banner, setBanner] = useState(null);
  const [busy, setBusy] = useState(false);

  const [onboardForm, setOnboardForm] = useState({ businessName: '', businessCategory: 'RETAIL' });
  const [qrForm, setQrForm] = useState({
    amount: '',
    usageMode: 'SINGLE_USE',
    description: '',
    expiresInMinutes: 60,
  });
  const [refundForm, setRefundForm] = useState({
    originalTransactionReference: '',
    amount: '',
    reason: '',
  });
  const [withdrawForm, setWithdrawForm] = useState({
    amount: '',
    destinationReference: '',
    description: '',
  });

  const loadAll = useCallback(async () => {
    try {
      const [wRes, txRes, nRes, cRes] = await Promise.all([
        api.get('/wallets/me'),
        api.get('/transactions', { params: { page: 0, size: 15 } }),
        api.get('/notifications?limit=15'),
        api.get('/notifications/unread-count'),
      ]);
      setWallet(wRes.data);
      setTransactions(txRes.data?.content || []);
      setNotifications(nRes.data || []);
      setUnreadCount(cRes.data?.unreadCount || 0);

      try {
        const mRes = await api.get('/merchants/me');
        setProfile(mRes.data);
        const rRes = await api.get('/merchants/payment-requests');
        setRequests(rRes.data || []);
      } catch (err) {
        if (err.response?.status === 404) {
          setProfile(null);
        }
      }
    } catch (err) {
      setBanner({ kind: 'err', text: extractApiError(err) });
    }
  }, []);

  useEffect(() => {
    loadAll();
  }, [loadAll]);

  const handleOnboard = async (e) => {
    e.preventDefault();
    setBanner(null);
    try {
      const res = await api.post('/merchants/profile', onboardForm);
      setProfile(res.data);
      setBanner({
        kind: 'ok',
        text: `Merchant profile submitted (${res.data.merchantCode}). Awaiting admin approval.`,
      });
    } catch (err) {
      setBanner({ kind: 'err', text: extractApiError(err) });
    }
  };

  const handleCreateQr = async (e) => {
    e.preventDefault();
    setBanner(null);
    try {
      const payload = {
        amount: qrForm.amount || null,
        usageMode: qrForm.usageMode,
        description: qrForm.description || undefined,
        expiresInMinutes: Number(qrForm.expiresInMinutes) || 60,
      };
      const res = await api.post('/merchants/payment-requests', payload);
      setBanner({
        kind: 'ok',
        text: `Created QR request ${res.data.requestCode}. Share token: ${res.data.qrToken}`,
      });
      setQrForm({ amount: '', usageMode: 'SINGLE_USE', description: '', expiresInMinutes: 60 });
      await loadAll();
    } catch (err) {
      setBanner({ kind: 'err', text: extractApiError(err) });
    }
  };

  const handleCancelRequest = async (code) => {
    try {
      await api.post(`/merchants/payment-requests/${code}/cancel`);
      await loadAll();
    } catch (err) {
      setBanner({ kind: 'err', text: extractApiError(err) });
    }
  };

  const handleRefund = async (e) => {
    e.preventDefault();
    setBanner(null);
    setBusy(true);
    try {
      const res = await api.post('/refunds', refundForm, {
        headers: { 'Idempotency-Key': newIdempotencyKey() },
      });
      setBanner({
        kind: 'ok',
        text: `Refunded ${formatInr(res.data.refundAmount)} (Remaining: ${formatInr(res.data.remainingRefundableAmount)})`,
      });
      setRefundForm({ originalTransactionReference: '', amount: '', reason: '' });
      await loadAll();
    } catch (err) {
      setBanner({ kind: 'err', text: extractApiError(err) });
    } finally {
      setBusy(false);
    }
  };

  const handleWithdraw = async (e) => {
    e.preventDefault();
    setBanner(null);
    setBusy(true);
    try {
      const res = await api.post(
        '/withdrawals',
        {
          amount: withdrawForm.amount,
          destinationReference: withdrawForm.destinationReference,
          description: withdrawForm.description || undefined,
        },
        { headers: { 'Idempotency-Key': newIdempotencyKey() } }
      );
      setBanner({
        kind: 'ok',
        text: `Withdrew ${formatInr(res.data.amount)} (Ref: ${res.data.reference})`,
      });
      setWithdrawForm({ amount: '', destinationReference: '', description: '' });
      await loadAll();
    } catch (err) {
      setBanner({ kind: 'err', text: extractApiError(err) });
    } finally {
      setBusy(false);
    }
  };

  const handleExportCsv = async () => {
    try {
      const res = await api.get('/transactions/export', {
        params: { format: 'csv' },
        responseType: 'blob',
      });
      const url = window.URL.createObjectURL(
        new Blob([res.data], { type: 'text/csv;charset=utf-8;' })
      );
      const a = document.createElement('a');
      a.href = url;
      a.download = 'ledgerx-merchant-statement.csv';
      a.click();
      window.URL.revokeObjectURL(url);
    } catch (err) {
      setBanner({ kind: 'err', text: extractApiError(err) });
    }
  };

  const handleCopyToken = (token) => {
    if (token && navigator.clipboard) {
      navigator.clipboard.writeText(token);
      setBanner({ kind: 'ok', text: 'Copied QR payment token to clipboard.' });
    }
  };

  const handleMarkAllRead = async () => {
    try {
      await api.post('/notifications/read-all');
      await loadAll();
    } catch (err) {
      setBanner({ kind: 'err', text: extractApiError(err) });
    }
  };

  const handleMarkOneRead = async (id) => {
    try {
      await api.post(`/notifications/${id}/read`);
      await loadAll();
    } catch (err) {
      setBanner({ kind: 'err', text: extractApiError(err) });
    }
  };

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

      <div className="grid gap-6 md:grid-cols-2">
        <div className="rounded-2xl border border-blue-700/20 bg-gradient-to-br from-blue-600 via-blue-700 to-slate-900 p-6 text-white shadow-md">
          <div className="flex items-start justify-between">
            <div>
              <p className="text-xs font-semibold uppercase tracking-widest text-blue-100">
                Settlement Wallet
              </p>
              <p className="mt-2 text-3xl font-bold text-white">{formatInr(wallet?.balance)}</p>
              <p className="mt-1 font-mono text-xs text-blue-100/80">{wallet?.walletCode}</p>
            </div>
            <StatusBadge status={wallet?.status} />
          </div>
          <button
            onClick={loadAll}
            className="mt-5 inline-flex items-center gap-1.5 rounded-xl border border-white/25 bg-white/10 px-3 py-1.5 text-xs font-medium text-white backdrop-blur-sm transition hover:bg-white/20"
          >
            <RefreshCw className="h-3.5 w-3.5" /> Refresh
          </button>
        </div>

        <div className="lx-card p-6">
          <div className="flex items-center justify-between">
            <h2 className="inline-flex items-center gap-2 text-lg font-semibold text-slate-900">
              <Store className="h-5 w-5 text-blue-600" /> Merchant Profile
            </h2>
            {profile && <StatusBadge status={profile.approvalStatus} />}
          </div>
          {!profile ? (
            <form onSubmit={handleOnboard} className="mt-4 space-y-3">
              <input
                required
                value={onboardForm.businessName}
                onChange={(e) => setOnboardForm((p) => ({ ...p, businessName: e.target.value }))}
                placeholder="Business Name"
                className="lx-input"
              />
              <input
                required
                value={onboardForm.businessCategory}
                onChange={(e) => setOnboardForm((p) => ({ ...p, businessCategory: e.target.value }))}
                placeholder="Category (e.g. FOOD_BEVERAGE)"
                className="lx-input"
              />
              <button className="lx-btn-primary">Submit for Approval</button>
            </form>
          ) : (
            <div className="mt-4 space-y-1 text-sm text-slate-600">
              <p className="text-lg font-semibold text-slate-900">{profile.businessName}</p>
              <p className="font-mono text-xs text-slate-500">
                {profile.merchantCode} · {profile.businessCategory}
              </p>
              {profile.approvalStatus === 'PENDING_APPROVAL' && (
                <p className="pt-2 text-xs text-amber-700">
                  Pending administrator approval before generating QR payment requests.
                </p>
              )}
            </div>
          )}
        </div>
      </div>

      <div className="grid gap-6 lg:grid-cols-3">
        <div className="lx-card p-6">
          <h2 className="mb-4 inline-flex items-center gap-2 text-lg font-semibold text-slate-900">
            <QrCode className="h-5 w-5 text-blue-600" /> Create QR Request
          </h2>
          <form onSubmit={handleCreateQr} className="space-y-3">
            <div className="grid gap-3 sm:grid-cols-2">
              <div>
                <label className="lx-label">Amount (INR)</label>
                <input
                  type="number"
                  step="0.01"
                  min="1"
                  required={qrForm.usageMode === 'SINGLE_USE'}
                  value={qrForm.amount}
                  onChange={(e) => setQrForm((p) => ({ ...p, amount: e.target.value }))}
                  placeholder="450.00"
                  className="lx-input"
                />
              </div>
              <div>
                <label className="lx-label">Mode</label>
                <select
                  value={qrForm.usageMode}
                  onChange={(e) => setQrForm((p) => ({ ...p, usageMode: e.target.value }))}
                  className="lx-input"
                >
                  <option value="SINGLE_USE">Single Use</option>
                  <option value="MULTI_USE">Multi Use</option>
                </select>
              </div>
            </div>
            <div>
              <label className="lx-label">Description</label>
              <input
                value={qrForm.description}
                onChange={(e) => setQrForm((p) => ({ ...p, description: e.target.value }))}
                placeholder="Bill #101"
                className="lx-input"
              />
            </div>
            <div>
              <label className="lx-label">Expires In (mins)</label>
              <input
                type="number"
                min="5"
                max="10080"
                value={qrForm.expiresInMinutes}
                onChange={(e) => setQrForm((p) => ({ ...p, expiresInMinutes: e.target.value }))}
                className="lx-input"
              />
            </div>
            <button disabled={profile?.approvalStatus !== 'ACTIVE'} className="lx-btn-primary w-full">
              Generate QR Token
            </button>
          </form>
        </div>

        <div className="lx-card p-6">
          <h2 className="mb-4 inline-flex items-center gap-2 text-lg font-semibold text-slate-900">
            <RotateCcw className="h-5 w-5 text-blue-600" /> Issue Refund
          </h2>
          <form onSubmit={handleRefund} className="space-y-3">
            <div>
              <label className="lx-label">Original Tx Reference</label>
              <input
                required
                value={refundForm.originalTransactionReference}
                onChange={(e) =>
                  setRefundForm((p) => ({ ...p, originalTransactionReference: e.target.value }))
                }
                placeholder="LDX-TX-..."
                className="lx-input font-mono"
              />
            </div>
            <div>
              <label className="lx-label">Refund Amount (INR)</label>
              <input
                required
                type="number"
                step="0.01"
                min="1"
                value={refundForm.amount}
                onChange={(e) => setRefundForm((p) => ({ ...p, amount: e.target.value }))}
                placeholder="150.00"
                className="lx-input"
              />
            </div>
            <div>
              <label className="lx-label">Reason</label>
              <input
                required
                minLength={3}
                value={refundForm.reason}
                onChange={(e) => setRefundForm((p) => ({ ...p, reason: e.target.value }))}
                placeholder="Item returned"
                className="lx-input"
              />
            </div>
            <button disabled={busy} className="lx-btn-primary w-full">
              Issue Refund
            </button>
          </form>
        </div>

        <div className="lx-card p-6">
          <h2 className="mb-4 inline-flex items-center gap-2 text-lg font-semibold text-slate-900">
            <ArrowUpRight className="h-5 w-5 text-blue-600" /> Withdraw Settlement
          </h2>
          <form onSubmit={handleWithdraw} className="space-y-3">
            <div>
              <label className="lx-label">Amount (INR)</label>
              <input
                required
                type="number"
                step="0.01"
                min="1"
                value={withdrawForm.amount}
                onChange={(e) => setWithdrawForm((p) => ({ ...p, amount: e.target.value }))}
                placeholder="500.00"
                className="lx-input"
              />
            </div>
            <div>
              <label className="lx-label">Bank / UPI Reference</label>
              <input
                required
                minLength={4}
                value={withdrawForm.destinationReference}
                onChange={(e) =>
                  setWithdrawForm((p) => ({ ...p, destinationReference: e.target.value }))
                }
                placeholder="HDFC000123456"
                className="lx-input"
              />
            </div>
            <div>
              <label className="lx-label">Note (Optional)</label>
              <input
                value={withdrawForm.description}
                onChange={(e) => setWithdrawForm((p) => ({ ...p, description: e.target.value }))}
                placeholder="Daily settlement"
                className="lx-input"
              />
            </div>
            <button disabled={busy} className="lx-btn-primary w-full">
              Withdraw INR
            </button>
          </form>
        </div>
      </div>

      <div className="lx-card p-6">
        <h2 className="mb-4 text-lg font-semibold text-slate-900">QR Payment Requests</h2>
        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm">
            <thead className="border-b border-slate-200 text-xs uppercase text-slate-500">
              <tr>
                <th className="py-2 pr-3">Code</th>
                <th className="py-2 pr-3">QR Token</th>
                <th className="py-2 pr-3">Amount</th>
                <th className="py-2 pr-3">Mode</th>
                <th className="py-2 pr-3">Status</th>
                <th className="py-2">Action</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {requests.length === 0 ? (
                <tr>
                  <td colSpan={6} className="py-6 text-center text-slate-400">
                    No payment requests yet.
                  </td>
                </tr>
              ) : (
                requests.map((r) => (
                  <tr key={r.requestCode} className="hover:bg-slate-50">
                    <td className="py-2.5 pr-3 font-mono text-xs text-slate-700">
                      {r.requestCode}
                    </td>
                    <td className="py-2.5 pr-3">
                      <div className="flex items-center gap-1.5">
                        <span className="font-mono text-[11px] font-medium text-blue-700">
                          {r.qrToken}
                        </span>
                        <button
                          type="button"
                          onClick={() => handleCopyToken(r.qrToken)}
                          className="rounded p-1 text-slate-400 hover:bg-slate-200/70 hover:text-slate-700"
                          title="Copy QR token"
                        >
                          <Copy className="h-3.5 w-3.5" />
                        </button>
                      </div>
                    </td>
                    <td className="py-2.5 pr-3 text-slate-900">
                      {r.amount ? formatInr(r.amount) : 'Open'}
                    </td>
                    <td className="py-2.5 pr-3 text-xs text-slate-600">{r.usageMode}</td>
                    <td className="py-2.5 pr-3">
                      <StatusBadge status={r.status} />
                    </td>
                    <td className="py-2.5">
                      {r.status === 'PENDING' && (
                        <button
                          onClick={() => handleCancelRequest(r.requestCode)}
                          className="inline-flex items-center gap-1 text-xs font-medium text-rose-600 hover:text-rose-700"
                        >
                          <XCircle className="h-3.5 w-3.5" /> Cancel
                        </button>
                      )}
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </div>

      <div className="grid gap-6 lg:grid-cols-3">
        <div className="lx-card p-6 lg:col-span-2">
          <div className="mb-4 flex items-center justify-between">
            <h2 className="text-lg font-semibold text-slate-900">Recent Merchant Transactions</h2>
            <button onClick={handleExportCsv} className="lx-btn-secondary !px-3 !py-1.5 text-xs">
              <Download className="h-3.5 w-3.5" /> Export CSV
            </button>
          </div>
          <div className="overflow-x-auto">
            <table className="w-full text-left text-sm">
              <thead className="border-b border-slate-200 text-xs uppercase text-slate-500">
                <tr>
                  <th className="py-2 pr-3">Transaction</th>
                  <th className="py-2 pr-3">Amount</th>
                  <th className="py-2 pr-3">Status</th>
                  <th className="py-2">Date (IST)</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {transactions.length === 0 ? (
                  <tr>
                    <td colSpan={4} className="py-6 text-center text-slate-400">
                      No transactions yet.
                    </td>
                  </tr>
                ) : (
                  transactions.map((tx) => {
                    const amt = getSignedAmountDisplay(tx, wallet?.walletCode);
                    const headline = getTransactionHeadline(tx, wallet?.walletCode);
                    return (
                      <tr
                        key={tx.reference}
                        onClick={() => setSelectedRef(tx.reference)}
                        className="cursor-pointer hover:bg-blue-50/50"
                        title="Click to view receipt"
                      >
                        <td className="py-2.5 pr-3">
                          <p className="text-sm font-semibold text-slate-900">{headline}</p>
                          {tx.description && (
                            <p className="text-xs text-slate-600">{tx.description}</p>
                          )}
                          <p className="mt-0.5 font-mono text-[11px] text-slate-400">{tx.reference}</p>
                        </td>
                        <td className={`py-2.5 pr-3 font-semibold tabular-nums whitespace-nowrap ${amt.className}`}>
                          {amt.text}
                        </td>
                        <td className="py-2.5 pr-3">
                          <StatusBadge status={tx.status} />
                        </td>
                        <td className="py-2.5 text-xs text-slate-500 whitespace-nowrap">{formatIst(tx.createdAt)}</td>
                      </tr>
                    );
                  })
                )}
              </tbody>
            </table>
          </div>
        </div>

        <div className="lx-card p-6">
          <div className="mb-4 flex items-center justify-between">
            <h2 className="inline-flex items-center gap-2 text-lg font-semibold text-slate-900">
              <Bell className="h-4 w-4 text-blue-600" />
              Notifications
              {unreadCount > 0 && (
                <span className="rounded-full bg-blue-600 px-2 py-0.5 text-[11px] font-bold text-white">
                  {unreadCount}
                </span>
              )}
            </h2>
            <button
              onClick={handleMarkAllRead}
              className="inline-flex items-center gap-1 text-xs text-slate-500 hover:text-blue-600"
            >
              <CheckCheck className="h-3.5 w-3.5" /> Read all
            </button>
          </div>
          <div className="max-h-80 space-y-2.5 overflow-y-auto pr-1">
            {notifications.length === 0 ? (
              <p className="py-6 text-center text-xs text-slate-400">
                No notifications yet (async via Kafka Outbox).
              </p>
            ) : (
              notifications.map((n) => (
                <button
                  key={n.id}
                  type="button"
                  disabled={n.read}
                  onClick={() => !n.read && handleMarkOneRead(n.id)}
                  className={`w-full rounded-xl border p-3 text-left transition ${
                    n.read
                      ? 'border-slate-200 bg-slate-50'
                      : 'cursor-pointer border-blue-200 bg-blue-50 hover:bg-blue-100/70'
                  }`}
                >
                  <p className="text-xs font-semibold text-slate-900">{n.title}</p>
                  <p className="mt-1 text-xs text-slate-600">{n.message}</p>
                  <p className="mt-1.5 text-[10px] text-slate-400">
                    {formatIst(n.createdAt)}
                    {!n.read ? ' · Click to mark read' : ''}
                  </p>
                </button>
              ))
            )}
          </div>
        </div>
      </div>

      <TransactionDetailModal
        reference={selectedRef}
        viewerWalletCode={wallet?.walletCode}
        onClose={() => setSelectedRef(null)}
      />
    </div>
  );
}
