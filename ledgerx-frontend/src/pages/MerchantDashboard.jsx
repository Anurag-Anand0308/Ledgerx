import { useCallback, useEffect, useState } from 'react';
import { QrCode, RefreshCw, RotateCcw, Store, XCircle } from 'lucide-react';
import { api, extractApiError, newIdempotencyKey } from '../lib/api';
import { formatInr, formatIst } from '../lib/format';
import { StatusBadge } from '../components/StatusBadge';

export function MerchantDashboard() {
  const [wallet, setWallet] = useState(null);
  const [profile, setProfile] = useState(null);
  const [requests, setRequests] = useState([]);
  const [transactions, setTransactions] = useState([]);
  const [banner, setBanner] = useState(null);

  const [onboardForm, setOnboardForm] = useState({ businessName: '', businessCategory: 'RETAIL' });
  const [qrForm, setQrForm] = useState({ amount: '', usageMode: 'SINGLE_USE', description: '', expiresInMinutes: 60 });
  const [refundForm, setRefundForm] = useState({ originalTransactionReference: '', amount: '', reason: '' });

  const loadAll = useCallback(async () => {
    try {
      const wRes = await api.get('/wallets/me');
      setWallet(wRes.data);
      const txRes = await api.get('/transactions', { params: { page: 0, size: 15 } });
      setTransactions(txRes.data?.content || []);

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
      setBanner({ kind: 'ok', text: `Merchant profile submitted (${res.data.merchantCode}). Awaiting admin approval.` });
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
      setBanner({ kind: 'ok', text: `Created QR request ${res.data.requestCode}. Share token: ${res.data.qrToken}` });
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
    }
  };

  return (
    <div className="space-y-6">
      {banner && (
        <div className={`rounded-xl border px-4 py-3 text-sm ${banner.kind === 'ok' ? 'border-emerald-500/40 bg-emerald-500/10 text-emerald-200' : 'border-rose-500/40 bg-rose-500/10 text-rose-200'}`}>
          {banner.text}
        </div>
      )}

      <div className="grid gap-6 md:grid-cols-2">
        <div className="lx-card border-gold-500/30 bg-gradient-to-br from-gold-500/15 via-obsidian-850 to-obsidian-900 p-6">
          <div className="flex items-start justify-between">
            <div>
              <p className="text-xs font-semibold uppercase tracking-widest text-gold-400">Settlement Wallet</p>
              <p className="mt-2 text-3xl font-bold text-ivory-50">{formatInr(wallet?.balance)}</p>
              <p className="mt-1 font-mono text-xs text-ivory-400">{wallet?.walletCode}</p>
            </div>
            <StatusBadge status={wallet?.status} />
          </div>
          <button onClick={loadAll} className="lx-btn-secondary mt-5 !py-1.5 text-xs">
            <RefreshCw className="h-3.5 w-3.5" /> Refresh
          </button>
        </div>

        <div className="lx-card p-6">
          <div className="flex items-center justify-between">
            <h2 className="inline-flex items-center gap-2 text-lg font-semibold text-ivory-50">
              <Store className="h-5 w-5 text-gold-500" /> Merchant Profile
            </h2>
            {profile && <StatusBadge status={profile.approvalStatus} />}
          </div>
          {!profile ? (
            <form onSubmit={handleOnboard} className="mt-4 space-y-3">
              <input required value={onboardForm.businessName} onChange={(e) => setOnboardForm((p) => ({ ...p, businessName: e.target.value }))} placeholder="Business Name" className="lx-input" />
              <input required value={onboardForm.businessCategory} onChange={(e) => setOnboardForm((p) => ({ ...p, businessCategory: e.target.value }))} placeholder="Category (e.g. FOOD_BEVERAGE)" className="lx-input" />
              <button className="lx-btn-primary">Submit for Approval</button>
            </form>
          ) : (
            <div className="mt-4 space-y-1 text-sm text-ivory-200">
              <p className="text-lg font-semibold text-ivory-50">{profile.businessName}</p>
              <p className="font-mono text-xs text-ivory-400">{profile.merchantCode} · {profile.businessCategory}</p>
              {profile.approvalStatus === 'PENDING_APPROVAL' && (
                <p className="pt-2 text-xs text-amber-300">Pending administrator approval before generating QR payment requests.</p>
              )}
            </div>
          )}
        </div>
      </div>

      <div className="grid gap-6 lg:grid-cols-2">
        <div className="lx-card p-6">
          <h2 className="mb-4 inline-flex items-center gap-2 text-lg font-semibold text-ivory-50">
            <QrCode className="h-5 w-5 text-gold-500" /> Create QR Payment Request
          </h2>
          <form onSubmit={handleCreateQr} className="grid gap-3 sm:grid-cols-2">
            <div>
              <label className="lx-label">Amount (INR)</label>
              <input type="number" step="0.01" min="1" required={qrForm.usageMode === 'SINGLE_USE'} value={qrForm.amount} onChange={(e) => setQrForm((p) => ({ ...p, amount: e.target.value }))} placeholder="450.00" className="lx-input" />
            </div>
            <div>
              <label className="lx-label">Mode</label>
              <select value={qrForm.usageMode} onChange={(e) => setQrForm((p) => ({ ...p, usageMode: e.target.value }))} className="lx-input">
                <option value="SINGLE_USE">Single Use</option>
                <option value="MULTI_USE">Multi Use</option>
              </select>
            </div>
            <div>
              <label className="lx-label">Description</label>
              <input value={qrForm.description} onChange={(e) => setQrForm((p) => ({ ...p, description: e.target.value }))} placeholder="Bill #101" className="lx-input" />
            </div>
            <div>
              <label className="lx-label">Expires In (mins)</label>
              <input type="number" min="5" max="10080" value={qrForm.expiresInMinutes} onChange={(e) => setQrForm((p) => ({ ...p, expiresInMinutes: e.target.value }))} className="lx-input" />
            </div>
            <div className="sm:col-span-2">
              <button disabled={profile?.approvalStatus !== 'ACTIVE'} className="lx-btn-primary">Generate QR Token</button>
            </div>
          </form>
        </div>

        <div className="lx-card p-6">
          <h2 className="mb-4 inline-flex items-center gap-2 text-lg font-semibold text-ivory-50">
            <RotateCcw className="h-5 w-5 text-gold-500" /> Issue Full / Partial Refund
          </h2>
          <form onSubmit={handleRefund} className="space-y-3">
            <div>
              <label className="lx-label">Original Transaction Reference</label>
              <input required value={refundForm.originalTransactionReference} onChange={(e) => setRefundForm((p) => ({ ...p, originalTransactionReference: e.target.value }))} placeholder="LDX-TX-..." className="lx-input font-mono" />
            </div>
            <div className="grid gap-3 sm:grid-cols-2">
              <div>
                <label className="lx-label">Refund Amount (INR)</label>
                <input required type="number" step="0.01" min="1" value={refundForm.amount} onChange={(e) => setRefundForm((p) => ({ ...p, amount: e.target.value }))} placeholder="150.00" className="lx-input" />
              </div>
              <div>
                <label className="lx-label">Reason</label>
                <input required minLength={3} value={refundForm.reason} onChange={(e) => setRefundForm((p) => ({ ...p, reason: e.target.value }))} placeholder="Item returned" className="lx-input" />
              </div>
            </div>
            <button className="lx-btn-primary">Issue Refund</button>
          </form>
        </div>
      </div>

      <div className="lx-card p-6">
        <h2 className="mb-4 text-lg font-semibold text-ivory-50">QR Payment Requests</h2>
        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm">
            <thead className="border-b border-obsidian-700 text-xs uppercase text-ivory-400">
              <tr>
                <th className="py-2 pr-3">Code</th>
                <th className="py-2 pr-3">QR Token</th>
                <th className="py-2 pr-3">Amount</th>
                <th className="py-2 pr-3">Mode</th>
                <th className="py-2 pr-3">Status</th>
                <th className="py-2">Action</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-obsidian-700/70">
              {requests.length === 0 ? (
                <tr><td colSpan={6} className="py-6 text-center text-ivory-500">No payment requests yet.</td></tr>
              ) : (
                requests.map((r) => (
                  <tr key={r.requestCode}>
                    <td className="py-2.5 pr-3 font-mono text-xs text-ivory-200">{r.requestCode}</td>
                    <td className="py-2.5 pr-3 font-mono text-[11px] text-gold-300">{r.qrToken}</td>
                    <td className="py-2.5 pr-3 text-ivory-50">{r.amount ? formatInr(r.amount) : 'Open'}</td>
                    <td className="py-2.5 pr-3 text-xs text-ivory-400">{r.usageMode}</td>
                    <td className="py-2.5 pr-3"><StatusBadge status={r.status} /></td>
                    <td className="py-2.5">
                      {r.status === 'PENDING' && (
                        <button onClick={() => handleCancelRequest(r.requestCode)} className="inline-flex items-center gap-1 text-xs text-rose-300 hover:text-rose-200">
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

      <div className="lx-card p-6">
        <h2 className="mb-4 text-lg font-semibold text-ivory-50">Recent Merchant Transactions</h2>
        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm">
            <thead className="border-b border-obsidian-700 text-xs uppercase text-ivory-400">
              <tr>
                <th className="py-2 pr-3">Reference</th>
                <th className="py-2 pr-3">Type</th>
                <th className="py-2 pr-3">Amount</th>
                <th className="py-2 pr-3">Status</th>
                <th className="py-2">Date (IST)</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-obsidian-700/70">
              {transactions.map((tx) => (
                <tr key={tx.reference}>
                  <td className="py-2.5 pr-3 font-mono text-xs text-ivory-200">{tx.reference}</td>
                  <td className="py-2.5 pr-3 text-xs text-ivory-400">{tx.type}</td>
                  <td className="py-2.5 pr-3 font-semibold text-ivory-50">{formatInr(tx.amount)}</td>
                  <td className="py-2.5 pr-3"><StatusBadge status={tx.status} /></td>
                  <td className="py-2.5 text-xs text-ivory-400">{formatIst(tx.createdAt)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
