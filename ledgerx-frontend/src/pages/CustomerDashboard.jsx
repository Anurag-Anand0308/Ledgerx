import { useCallback, useEffect, useState } from 'react';
import {
  ArrowDownLeft,
  ArrowUpRight,
  Bell,
  CheckCheck,
  Copy,
  Download,
  QrCode,
  RefreshCw,
  Search,
  Send,
  Wallet,
} from 'lucide-react';
import { api, extractApiError, newIdempotencyKey } from '../lib/api';
import { formatInr, formatIst } from '../lib/format';
import { StatusBadge } from '../components/StatusBadge';

export function CustomerDashboard() {
  const [wallet, setWallet] = useState(null);
  const [txPage, setTxPage] = useState({ content: [], page: 0, totalPages: 1, totalElements: 0 });
  const [filters, setFilters] = useState({ type: '', status: '', reference: '' });
  const [page, setPage] = useState(0);

  const [notifications, setNotifications] = useState([]);
  const [unreadCount, setUnreadCount] = useState(0);

  const [activeTab, setActiveTab] = useState('deposit');
  const [banner, setBanner] = useState(null); // { kind: 'ok' | 'err' | 'warn', text }
  const [busy, setBusy] = useState(false);

  // Forms
  const [depositForm, setDepositForm] = useState({ amount: '', description: '' });
  const [withdrawForm, setWithdrawForm] = useState({ amount: '', destinationReference: '', description: '' });
  const [transferForm, setTransferForm] = useState({ identifier: '', recipientWalletCode: '', maskedName: '', amount: '', description: '' });
  const [qrForm, setQrForm] = useState({ qrToken: '', resolved: null, amount: '', description: '' });

  const loadWalletAndAlerts = useCallback(async () => {
    const [wRes, nRes, cRes] = await Promise.all([
      api.get('/wallets/me'),
      api.get('/notifications?limit=15'),
      api.get('/notifications/unread-count'),
    ]);
    setWallet(wRes.data);
    setNotifications(nRes.data || []);
    setUnreadCount(cRes.data?.unreadCount || 0);
  }, []);

  const loadTransactions = useCallback(async () => {
    const params = { page, size: 10 };
    if (filters.type) params.type = filters.type;
    if (filters.status) params.status = filters.status;
    if (filters.reference.trim()) params.reference = filters.reference.trim();
    const res = await api.get('/transactions', { params });
    setTxPage(res.data);
  }, [page, filters]);

  const refreshAll = useCallback(async () => {
    try {
      await Promise.all([loadWalletAndAlerts(), loadTransactions()]);
    } catch (err) {
      setBanner({ kind: 'err', text: extractApiError(err) });
    }
  }, [loadWalletAndAlerts, loadTransactions]);

  useEffect(() => {
    refreshAll();
  }, [refreshAll]);

  const handleCopyWalletCode = () => {
    if (wallet?.walletCode && navigator.clipboard) {
      navigator.clipboard.writeText(wallet.walletCode);
      setBanner({ kind: 'ok', text: `Copied wallet code ${wallet.walletCode}` });
    }
  };

  const handleDeposit = async (e) => {
    e.preventDefault();
    setBanner(null);
    setBusy(true);
    try {
      const res = await api.post(
        '/deposits',
        { amount: depositForm.amount, description: depositForm.description || undefined },
        { headers: { 'Idempotency-Key': newIdempotencyKey() } }
      );
      setBanner({ kind: 'ok', text: `Deposited ${formatInr(res.data.amount)} (Ref: ${res.data.reference})` });
      setDepositForm({ amount: '', description: '' });
      await refreshAll();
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
      setBanner({ kind: 'ok', text: `Withdrew ${formatInr(res.data.amount)} (Ref: ${res.data.reference})` });
      setWithdrawForm({ amount: '', destinationReference: '', description: '' });
      await refreshAll();
    } catch (err) {
      setBanner({ kind: 'err', text: extractApiError(err) });
    } finally {
      setBusy(false);
    }
  };

  const handleLookup = async () => {
    if (!transferForm.identifier.trim()) return;
    setBanner(null);
    try {
      const res = await api.get('/users/lookup', { params: { identifier: transferForm.identifier.trim() } });
      setTransferForm((p) => ({
        ...p,
        recipientWalletCode: res.data.walletCode,
        maskedName: res.data.maskedName,
      }));
    } catch (err) {
      setTransferForm((p) => ({ ...p, recipientWalletCode: '', maskedName: '' }));
      setBanner({ kind: 'err', text: extractApiError(err) });
    }
  };

  const handleTransfer = async (e) => {
    e.preventDefault();
    setBanner(null);
    setBusy(true);
    try {
      const res = await api.post(
        '/transfers',
        {
          recipientWalletCode: transferForm.recipientWalletCode,
          amount: transferForm.amount,
          description: transferForm.description || undefined,
        },
        { headers: { 'Idempotency-Key': newIdempotencyKey() } }
      );
      const isHeld = res.status === 202 || res.data.status === 'PENDING_REVIEW';
      setBanner({
        kind: isHeld ? 'warn' : 'ok',
        text: isHeld
          ? `Transfer held for review (Ref: ${res.data.reference}). An administrator will review it shortly.`
          : `Sent ${formatInr(res.data.amount)} to ${res.data.targetWalletCode} (Ref: ${res.data.reference})`,
      });
      setTransferForm({ identifier: '', recipientWalletCode: '', maskedName: '', amount: '', description: '' });
      await refreshAll();
    } catch (err) {
      setBanner({ kind: 'err', text: extractApiError(err) });
    } finally {
      setBusy(false);
    }
  };

  const handleResolveQr = async () => {
    if (!qrForm.qrToken.trim()) return;
    setBanner(null);
    try {
      const res = await api.get(`/payments/requests/${encodeURIComponent(qrForm.qrToken.trim())}`);
      setQrForm((p) => ({
        ...p,
        resolved: res.data,
        amount: res.data.amount || p.amount,
      }));
    } catch (err) {
      setQrForm((p) => ({ ...p, resolved: null }));
      setBanner({ kind: 'err', text: extractApiError(err) });
    }
  };

  const handlePayQr = async (e) => {
    e.preventDefault();
    setBanner(null);
    setBusy(true);
    try {
      const res = await api.post(
        '/payments/pay',
        {
          qrToken: qrForm.qrToken.trim(),
          amount: qrForm.amount,
          description: qrForm.description || undefined,
        },
        { headers: { 'Idempotency-Key': newIdempotencyKey() } }
      );
      setBanner({ kind: 'ok', text: `Paid ${formatInr(res.data.amount)} to merchant (Ref: ${res.data.reference})` });
      setQrForm({ qrToken: '', resolved: null, amount: '', description: '' });
      await refreshAll();
    } catch (err) {
      setBanner({ kind: 'err', text: extractApiError(err) });
    } finally {
      setBusy(false);
    }
  };

  const handleExportCsv = async () => {
    try {
      const res = await api.get('/transactions/export', { params: { format: 'csv' }, responseType: 'blob' });
      const url = window.URL.createObjectURL(new Blob([res.data], { type: 'text/csv;charset=utf-8;' }));
      const a = document.createElement('a');
      a.href = url;
      a.download = 'ledgerx-statement.csv';
      a.click();
      window.URL.revokeObjectURL(url);
    } catch (err) {
      setBanner({ kind: 'err', text: extractApiError(err) });
    }
  };

  const handleMarkAllRead = async () => {
    try {
      await api.post('/notifications/read-all');
      await loadWalletAndAlerts();
    } catch (err) {
      setBanner({ kind: 'err', text: extractApiError(err) });
    }
  };

  const handleMarkOneRead = async (id) => {
    try {
      await api.post(`/notifications/${id}/read`);
      await loadWalletAndAlerts();
    } catch (err) {
      setBanner({ kind: 'err', text: extractApiError(err) });
    }
  };

  const tabs = [
    { id: 'deposit', label: 'Deposit', icon: ArrowDownLeft },
    { id: 'transfer', label: 'Send P2P', icon: Send },
    { id: 'qr', label: 'Pay QR', icon: QrCode },
    { id: 'withdraw', label: 'Withdraw', icon: ArrowUpRight },
  ];

  return (
    <div className="space-y-6">
      {banner && (
        <div
          className={`rounded-xl border px-4 py-3 text-sm ${
            banner.kind === 'ok'
              ? 'border-emerald-500/40 bg-emerald-500/10 text-emerald-200'
              : banner.kind === 'warn'
                ? 'border-amber-500/40 bg-amber-500/10 text-amber-200'
                : 'border-rose-500/40 bg-rose-500/10 text-rose-200'
          }`}
        >
          {banner.text}
        </div>
      )}

      {/* Top Row: Wallet Card + Action Panel */}
      <div className="grid gap-6 lg:grid-cols-3">
        <div className="lx-card relative overflow-hidden border-gold-500/30 bg-gradient-to-br from-gold-500/20 via-obsidian-850 to-obsidian-900 p-6">
          <div className="flex items-start justify-between">
            <div>
              <p className="text-xs font-semibold uppercase tracking-widest text-gold-400">Available Balance</p>
              <p className="mt-2 text-3xl font-bold tracking-tight text-ivory-50">
                {formatInr(wallet?.balance)}
              </p>
            </div>
            <StatusBadge status={wallet?.status} />
          </div>

          <div className="mt-6 flex items-center justify-between rounded-xl border border-obsidian-700 bg-obsidian-950/70 px-3.5 py-2.5">
            <div>
              <p className="text-[10px] uppercase tracking-wider text-ivory-500">Wallet Code</p>
              <p className="font-mono text-sm text-gold-300">{wallet?.walletCode || '—'}</p>
            </div>
            <button onClick={handleCopyWalletCode} className="rounded-lg p-1.5 text-ivory-400 hover:bg-obsidian-800 hover:text-gold-400" title="Copy code">
              <Copy className="h-4 w-4" />
            </button>
          </div>

          {wallet?.frozenReason && (
            <p className="mt-3 text-xs text-rose-300">Frozen reason: {wallet.frozenReason}</p>
          )}

          <div className="mt-5 flex items-center justify-between text-xs text-ivory-400">
            <span className="inline-flex items-center gap-1.5">
              <Wallet className="h-3.5 w-3.5 text-gold-500" /> INR Double-Entry Ledger
            </span>
            <button onClick={refreshAll} className="inline-flex items-center gap-1 hover:text-gold-400">
              <RefreshCw className="h-3.5 w-3.5" /> Refresh
            </button>
          </div>
        </div>

        <div className="lx-card p-6 lg:col-span-2">
          <div className="mb-5 flex flex-wrap gap-2">
            {tabs.map(({ id, label, icon: Icon }) => (
              <button
                key={id}
                onClick={() => setActiveTab(id)}
                className={`inline-flex items-center gap-1.5 rounded-xl px-3.5 py-2 text-sm font-medium transition ${
                  activeTab === id
                    ? 'bg-gold-500 text-obsidian-950'
                    : 'bg-obsidian-800 text-ivory-200 hover:bg-obsidian-700/80'
                }`}
              >
                <Icon className="h-4 w-4" /> {label}
              </button>
            ))}
          </div>

          {activeTab === 'deposit' && (
            <form onSubmit={handleDeposit} className="grid gap-4 sm:grid-cols-2">
              <div>
                <label className="lx-label">Amount (INR)</label>
                <input required type="number" step="0.01" min="1" value={depositForm.amount} onChange={(e) => setDepositForm((p) => ({ ...p, amount: e.target.value }))} placeholder="1000.00" className="lx-input" />
              </div>
              <div>
                <label className="lx-label">Note (Optional)</label>
                <input value={depositForm.description} onChange={(e) => setDepositForm((p) => ({ ...p, description: e.target.value }))} placeholder="Wallet top-up" className="lx-input" />
              </div>
              <div className="sm:col-span-2">
                <button disabled={busy} className="lx-btn-primary">
                  <ArrowDownLeft className="h-4 w-4" /> {busy ? 'Processing...' : 'Deposit Simulated INR'}
                </button>
              </div>
            </form>
          )}

          {activeTab === 'transfer' && (
            <form onSubmit={handleTransfer} className="space-y-4">
              <div className="flex gap-2">
                <div className="flex-1">
                  <label className="lx-label">Recipient (Wallet Code / Email / Mobile)</label>
                  <input value={transferForm.identifier} onChange={(e) => setTransferForm((p) => ({ ...p, identifier: e.target.value }))} placeholder="priya@example.com or LDX-W-..." className="lx-input" />
                </div>
                <button type="button" onClick={handleLookup} className="lx-btn-secondary self-end">
                  <Search className="h-4 w-4" /> Verify
                </button>
              </div>
              {transferForm.maskedName && (
                <div className="rounded-xl border border-emerald-500/30 bg-emerald-500/10 px-3.5 py-2 text-sm text-emerald-200">
                  Verified recipient: <strong>{transferForm.maskedName}</strong> ({transferForm.recipientWalletCode})
                </div>
              )}
              <div className="grid gap-4 sm:grid-cols-2">
                <div>
                  <label className="lx-label">Amount (INR)</label>
                  <input required type="number" step="0.01" min="1" value={transferForm.amount} onChange={(e) => setTransferForm((p) => ({ ...p, amount: e.target.value }))} placeholder="250.00" className="lx-input" />
                </div>
                <div>
                  <label className="lx-label">Note (Optional)</label>
                  <input value={transferForm.description} onChange={(e) => setTransferForm((p) => ({ ...p, description: e.target.value }))} placeholder="Dinner split" className="lx-input" />
                </div>
              </div>
              <button disabled={busy || !transferForm.recipientWalletCode} className="lx-btn-primary">
                <Send className="h-4 w-4" /> {busy ? 'Sending...' : 'Send Money'}
              </button>
            </form>
          )}

          {activeTab === 'qr' && (
            <form onSubmit={handlePayQr} className="space-y-4">
              <div className="flex gap-2">
                <div className="flex-1">
                  <label className="lx-label">Opaque QR Payment Token</label>
                  <input required value={qrForm.qrToken} onChange={(e) => setQrForm((p) => ({ ...p, qrToken: e.target.value }))} placeholder="Paste merchant QR token" className="lx-input font-mono" />
                </div>
                <button type="button" onClick={handleResolveQr} className="lx-btn-secondary self-end">
                  <Search className="h-4 w-4" /> Resolve
                </button>
              </div>
              {qrForm.resolved && (
                <div className="rounded-xl border border-obsidian-600 bg-obsidian-900 px-4 py-3 text-sm">
                  <p className="font-semibold text-ivory-50">{qrForm.resolved.merchantBusinessName}</p>
                  <p className="text-xs text-ivory-400">
                    {qrForm.resolved.description || 'Payment request'} · {qrForm.resolved.usageMode} · <StatusBadge status={qrForm.resolved.status} />
                  </p>
                </div>
              )}
              <div className="grid gap-4 sm:grid-cols-2">
                <div>
                  <label className="lx-label">Amount (INR)</label>
                  <input required type="number" step="0.01" min="1" readOnly={Boolean(qrForm.resolved?.amount)} value={qrForm.amount} onChange={(e) => setQrForm((p) => ({ ...p, amount: e.target.value }))} placeholder="450.00" className="lx-input" />
                </div>
                <div>
                  <label className="lx-label">Note (Optional)</label>
                  <input value={qrForm.description} onChange={(e) => setQrForm((p) => ({ ...p, description: e.target.value }))} placeholder="Invoice payment" className="lx-input" />
                </div>
              </div>
              <button disabled={busy} className="lx-btn-primary">
                <QrCode className="h-4 w-4" /> {busy ? 'Paying...' : 'Pay Merchant'}
              </button>
            </form>
          )}

          {activeTab === 'withdraw' && (
            <form onSubmit={handleWithdraw} className="grid gap-4 sm:grid-cols-3">
              <div>
                <label className="lx-label">Amount (INR)</label>
                <input required type="number" step="0.01" min="1" value={withdrawForm.amount} onChange={(e) => setWithdrawForm((p) => ({ ...p, amount: e.target.value }))} placeholder="500.00" className="lx-input" />
              </div>
              <div>
                <label className="lx-label">Bank / UPI Reference</label>
                <input required minLength={4} value={withdrawForm.destinationReference} onChange={(e) => setWithdrawForm((p) => ({ ...p, destinationReference: e.target.value }))} placeholder="HDFC000123456" className="lx-input" />
              </div>
              <div>
                <label className="lx-label">Note (Optional)</label>
                <input value={withdrawForm.description} onChange={(e) => setWithdrawForm((p) => ({ ...p, description: e.target.value }))} placeholder="Self payout" className="lx-input" />
              </div>
              <div className="sm:col-span-3">
                <button disabled={busy} className="lx-btn-primary">
                  <ArrowUpRight className="h-4 w-4" /> {busy ? 'Withdrawing...' : 'Withdraw Simulated INR'}
                </button>
              </div>
            </form>
          )}
        </div>
      </div>

      {/* Bottom Row: Transaction History + Notifications */}
      <div className="grid gap-6 lg:grid-cols-3">
        <div className="lx-card p-6 lg:col-span-2">
          <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
            <div>
              <h2 className="text-lg font-semibold text-ivory-50">Transaction History</h2>
              <p className="text-xs text-ivory-400">{txPage.totalElements} total records</p>
            </div>
            <div className="flex flex-wrap gap-2">
              <input
                value={filters.reference}
                onChange={(e) => { setPage(0); setFilters((p) => ({ ...p, reference: e.target.value })); }}
                placeholder="Search ref..."
                className="lx-input !w-36 !py-1.5 font-mono text-xs"
              />
              <select value={filters.type} onChange={(e) => { setPage(0); setFilters((p) => ({ ...p, type: e.target.value })); }} className="lx-input !w-auto !py-1.5 text-xs">
                <option value="">All Types</option>
                <option value="DEPOSIT">Deposit</option>
                <option value="WITHDRAWAL">Withdrawal</option>
                <option value="P2P_TRANSFER">P2P Transfer</option>
                <option value="MERCHANT_PAYMENT">Merchant Payment</option>
                <option value="REFUND">Refund</option>
                <option value="REVERSAL">Reversal</option>
              </select>
              <select value={filters.status} onChange={(e) => { setPage(0); setFilters((p) => ({ ...p, status: e.target.value })); }} className="lx-input !w-auto !py-1.5 text-xs">
                <option value="">All Statuses</option>
                <option value="SUCCESS">Success</option>
                <option value="FAILED">Failed</option>
                <option value="PENDING_REVIEW">Pending Review</option>
                <option value="REVERSED">Reversed</option>
              </select>
              <button onClick={handleExportCsv} className="lx-btn-secondary !px-3 !py-1.5 text-xs">
                <Download className="h-3.5 w-3.5" /> CSV
              </button>
            </div>
          </div>

          <div className="overflow-x-auto">
            <table className="w-full text-left text-sm">
              <thead className="border-b border-obsidian-700 text-xs uppercase tracking-wider text-ivory-400">
                <tr>
                  <th className="py-2.5 pr-3">Reference</th>
                  <th className="py-2.5 pr-3">Type</th>
                  <th className="py-2.5 pr-3">Amount</th>
                  <th className="py-2.5 pr-3">Status</th>
                  <th className="py-2.5">Date (IST)</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-obsidian-700/70">
                {txPage.content.length === 0 ? (
                  <tr>
                    <td colSpan={5} className="py-8 text-center text-ivory-500">No transactions yet.</td>
                  </tr>
                ) : (
                  txPage.content.map((tx) => (
                    <tr key={tx.reference} className="hover:bg-obsidian-800/60">
                      <td className="py-3 pr-3 font-mono text-xs text-ivory-200">{tx.reference}</td>
                      <td className="py-3 pr-3 text-xs text-ivory-400">{tx.type.replaceAll('_', ' ')}</td>
                      <td className="py-3 pr-3 font-semibold text-ivory-50">{formatInr(tx.amount)}</td>
                      <td className="py-3 pr-3"><StatusBadge status={tx.status} /></td>
                      <td className="py-3 text-xs text-ivory-400">{formatIst(tx.createdAt)}</td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>

          <div className="mt-4 flex items-center justify-between text-xs text-ivory-400">
            <span>Page {txPage.page + 1} of {Math.max(1, txPage.totalPages)}</span>
            <div className="flex gap-2">
              <button disabled={page <= 0} onClick={() => setPage((p) => p - 1)} className="lx-btn-secondary !px-3 !py-1.5 text-xs">Prev</button>
              <button disabled={txPage.last || page + 1 >= txPage.totalPages} onClick={() => setPage((p) => p + 1)} className="lx-btn-secondary !px-3 !py-1.5 text-xs">Next</button>
            </div>
          </div>
        </div>

        <div className="lx-card p-6">
          <div className="mb-4 flex items-center justify-between">
            <h2 className="inline-flex items-center gap-2 text-lg font-semibold text-ivory-50">
              <Bell className="h-4 w-4 text-gold-500" />
              Notifications
              {unreadCount > 0 && (
                <span className="rounded-full bg-gold-500 px-2 py-0.5 text-[11px] font-bold text-obsidian-950">{unreadCount}</span>
              )}
            </h2>
            <button onClick={handleMarkAllRead} className="inline-flex items-center gap-1 text-xs text-ivory-400 hover:text-gold-400">
              <CheckCheck className="h-3.5 w-3.5" /> Read all
            </button>
          </div>
          <div className="space-y-2.5 max-h-80 overflow-y-auto pr-1">
            {notifications.length === 0 ? (
              <p className="py-6 text-center text-xs text-ivory-500">No notifications yet (async via Kafka Outbox).</p>
            ) : (
              notifications.map((n) => (
                <button
                  key={n.id}
                  type="button"
                  disabled={n.read}
                  onClick={() => !n.read && handleMarkOneRead(n.id)}
                  className={`w-full rounded-xl border p-3 text-left transition ${n.read ? 'border-obsidian-700 bg-obsidian-900/70' : 'cursor-pointer border-gold-500/35 bg-gold-500/10 hover:bg-gold-500/15'}`}
                >
                  <p className="text-xs font-semibold text-ivory-50">{n.title}</p>
                  <p className="mt-1 text-xs text-ivory-200">{n.message}</p>
                  <p className="mt-1.5 text-[10px] text-ivory-500">{formatIst(n.createdAt)}{!n.read ? ' · Click to mark read' : ''}</p>
                </button>
              ))
            )}
          </div>
        </div>
      </div>
    </div>
  );
}
