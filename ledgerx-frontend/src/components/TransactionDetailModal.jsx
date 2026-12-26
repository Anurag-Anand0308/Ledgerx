import { useEffect, useState } from 'react';
import { BookOpen, CheckCircle2, Copy, Receipt, RotateCcw, X } from 'lucide-react';
import { api, extractApiError } from '../lib/api';
import { formatInr, formatIst, getSignedAmountDisplay, getTransactionHeadline } from '../lib/format';
import { StatusBadge } from './StatusBadge';

export function TransactionDetailModal({ reference, viewerWalletCode = null, isAdmin = false, onClose, onReversed }) {
  const [tx, setTx] = useState(null);
  const [refund, setRefund] = useState(null);
  const [ledger, setLedger] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [copied, setCopied] = useState(false);

  const [reverseReason, setReverseReason] = useState('');
  const [reversing, setReversing] = useState(false);
  const [reverseFeedback, setReverseFeedback] = useState(null);

  useEffect(() => {
    if (!reference) return;
    let active = true;
    setLoading(true);
    setError('');
    setTx(null);
    setRefund(null);
    setLedger([]);
    setReverseFeedback(null);

    async function load() {
      try {
        const txRes = await api.get(`/transactions/${encodeURIComponent(reference)}`);
        if (!active) return;
        setTx(txRes.data);

        if (txRes.data.type === 'REFUND' || txRes.data.type === 'REVERSAL') {
          try {
            const refRes = await api.get(`/refunds/${encodeURIComponent(reference)}`);
            if (active) setRefund(refRes.data);
          } catch {
            // Optional receipt metadata — ignore if unavailable
          }
        }

        if (isAdmin) {
          try {
            const ledRes = await api.get(`/transactions/${encodeURIComponent(reference)}/ledger`);
            if (active) setLedger(ledRes.data || []);
          } catch {
            if (active) setLedger([]);
          }
        }
      } catch (err) {
        if (active) setError(extractApiError(err));
      } finally {
        if (active) setLoading(false);
      }
    }

    load();
    return () => {
      active = false;
    };
  }, [reference, isAdmin]);

  if (!reference) return null;

  const handleCopy = (value) => {
    if (value && navigator.clipboard) {
      navigator.clipboard.writeText(value);
      setCopied(true);
      setTimeout(() => setCopied(false), 1500);
    }
  };

  const canAdminReverse =
    isAdmin &&
    tx &&
    tx.status === 'SUCCESS' &&
    (tx.type === 'P2P_TRANSFER' || tx.type === 'MERCHANT_PAYMENT');

  const handleReverse = async (e) => {
    e.preventDefault();
    if (!reverseReason.trim() || reverseReason.trim().length < 3) return;
    setReversing(true);
    setReverseFeedback(null);
    try {
      const res = await api.post(`/admin/transactions/${encodeURIComponent(tx.reference)}/reverse`, {
        reason: reverseReason.trim(),
      });
      setReverseFeedback({
        kind: 'ok',
        text: `Reversed via ${res.data.reference} (${formatInr(res.data.refundAmount)}).`,
      });
      setReverseReason('');
      // Refresh receipt & ledger
      const [txRes, ledRes] = await Promise.all([
        api.get(`/transactions/${encodeURIComponent(reference)}`),
        api.get(`/transactions/${encodeURIComponent(reference)}/ledger`),
      ]);
      setTx(txRes.data);
      setLedger(ledRes.data || []);
      if (onReversed) onReversed();
    } catch (err) {
      setReverseFeedback({ kind: 'err', text: extractApiError(err) });
    } finally {
      setReversing(false);
    }
  };

  const totalDebitPaise = ledger
    .filter((e) => e.entryType === 'DEBIT')
    .reduce((acc, e) => acc + Math.round(Number(e.amount) * 100), 0);
  const totalCreditPaise = ledger
    .filter((e) => e.entryType === 'CREDIT')
    .reduce((acc, e) => acc + Math.round(Number(e.amount) * 100), 0);
  const isBalanced = ledger.length > 0 && totalDebitPaise === totalCreditPaise;

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/40 p-4 backdrop-blur-xs"
      onClick={onClose}
    >
      <div
        className="max-h-[90vh] w-full max-w-2xl overflow-y-auto rounded-2xl border border-slate-200 bg-white shadow-xl"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="flex items-center justify-between border-b border-slate-200 px-6 py-4">
          <div className="flex items-center gap-2.5">
            <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-blue-50 text-blue-600">
              <Receipt className="h-5 w-5" />
            </div>
            <div>
              <h3 className="text-base font-bold text-slate-900">Transaction Receipt</h3>
              <p className="font-mono text-xs text-slate-500">{reference}</p>
            </div>
          </div>
          <button
            onClick={onClose}
            className="rounded-lg p-1.5 text-slate-400 hover:bg-slate-100 hover:text-slate-700"
            aria-label="Close receipt"
          >
            <X className="h-5 w-5" />
          </button>
        </div>

        <div className="space-y-5 p-6">
          {loading ? (
            <p className="py-10 text-center text-sm text-slate-500">Loading receipt details...</p>
          ) : error ? (
            <div className="rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
              {error}
            </div>
          ) : tx ? (
            <>
              <div className="flex flex-wrap items-center justify-between gap-4 rounded-xl border border-slate-200 bg-slate-50 p-4">
                <div>
                  <p className="text-xs font-semibold uppercase tracking-wider text-slate-500">
                    {getTransactionHeadline(tx, isAdmin ? null : viewerWalletCode)}
                  </p>
                  {(() => {
                    const amt = isAdmin
                      ? { text: formatInr(tx.amount), className: 'text-slate-900' }
                      : getSignedAmountDisplay(tx, viewerWalletCode);
                    return (
                      <p className={`mt-1 text-2xl font-bold tabular-nums ${amt.className}`}>
                        {amt.text}
                      </p>
                    );
                  })()}
                </div>
                <div className="flex items-center gap-2">
                  <StatusBadge status={tx.status} />
                  <button
                    type="button"
                    onClick={() => handleCopy(tx.reference)}
                    className="lx-btn-secondary !px-2.5 !py-1.5 text-xs"
                  >
                    <Copy className="h-3.5 w-3.5" />
                    {copied ? 'Copied' : 'Copy Ref'}
                  </button>
                </div>
              </div>

              <div className="grid gap-3 text-sm sm:grid-cols-2">
                <div className="rounded-xl border border-slate-200 p-3">
                  <p className="text-[11px] font-semibold uppercase tracking-wider text-slate-400">From</p>
                  <p className="mt-1 text-xs font-medium text-slate-900">
                    {tx.sourceDisplayName || (tx.sourceWalletCode ? 'Wallet User' : 'System Clearing')}
                  </p>
                  {isAdmin && tx.sourceWalletCode && (
                    <p className="font-mono text-[11px] text-slate-500">{tx.sourceWalletCode}</p>
                  )}
                </div>
                <div className="rounded-xl border border-slate-200 p-3">
                  <p className="text-[11px] font-semibold uppercase tracking-wider text-slate-400">To</p>
                  <p className="mt-1 text-xs font-medium text-slate-900">
                    {tx.targetDisplayName || (tx.targetWalletCode ? 'Wallet User' : 'System Clearing')}
                  </p>
                  {isAdmin && tx.targetWalletCode && (
                    <p className="font-mono text-[11px] text-slate-500">{tx.targetWalletCode}</p>
                  )}
                </div>
                <div className="rounded-xl border border-slate-200 p-3">
                  <p className="text-[11px] font-semibold uppercase tracking-wider text-slate-400">Created (IST)</p>
                  <p className="mt-1 text-xs text-slate-700">{formatIst(tx.createdAt)}</p>
                </div>
                <div className="rounded-xl border border-slate-200 p-3">
                  <p className="text-[11px] font-semibold uppercase tracking-wider text-slate-400">Completed (IST)</p>
                  <p className="mt-1 text-xs text-slate-700">{formatIst(tx.completedAt)}</p>
                </div>
                {tx.description && (
                  <div className="rounded-xl border border-slate-200 p-3 sm:col-span-2">
                    <p className="text-[11px] font-semibold uppercase tracking-wider text-slate-400">Description</p>
                    <p className="mt-1 text-xs text-slate-800">{tx.description}</p>
                  </div>
                )}
                {tx.externalReference && (
                  <div className="rounded-xl border border-slate-200 p-3">
                    <p className="text-[11px] font-semibold uppercase tracking-wider text-slate-400">External Ref</p>
                    <p className="mt-1 font-mono text-xs text-slate-800">{tx.externalReference}</p>
                  </div>
                )}
                {tx.failureCode && (
                  <div className="rounded-xl border border-rose-200 bg-rose-50 p-3">
                    <p className="text-[11px] font-semibold uppercase tracking-wider text-rose-600">Failure Code</p>
                    <p className="mt-1 font-mono text-xs font-medium text-rose-700">{tx.failureCode}</p>
                  </div>
                )}
              </div>

              {refund && (
                <div className="rounded-xl border border-violet-200 bg-violet-50/70 p-4">
                  <p className="mb-2 text-xs font-bold uppercase tracking-wider text-violet-800">
                    Refund / Reversal Receipt
                  </p>
                  <div className="grid gap-2 text-xs sm:grid-cols-2">
                    <p className="text-slate-700">
                      Original Ref:{' '}
                      <span className="font-mono font-semibold text-slate-900">{refund.originalTransactionReference}</span>
                    </p>
                    <p className="text-slate-700">
                      Original Amount:{' '}
                      <span className="font-semibold text-slate-900">{formatInr(refund.originalAmount)}</span>
                    </p>
                    <p className="text-slate-700">
                      Total Refunded:{' '}
                      <span className="font-semibold text-slate-900">{formatInr(refund.totalRefundedAmount)}</span>
                    </p>
                    <p className="text-slate-700">
                      Remaining Refundable:{' '}
                      <span className="font-semibold text-slate-900">{formatInr(refund.remainingRefundableAmount)}</span>
                    </p>
                  </div>
                </div>
              )}

              {isAdmin && (
                <div className="space-y-3 border-t border-slate-200 pt-4">
                  <div className="flex items-center justify-between">
                    <h4 className="inline-flex items-center gap-2 text-sm font-bold text-slate-900">
                      <BookOpen className="h-4 w-4 text-blue-600" />
                      Immutable Double-Entry Ledger Lines
                    </h4>
                    {ledger.length > 0 && (
                      <span
                        className={`inline-flex items-center gap-1 rounded-full border px-2.5 py-0.5 text-[11px] font-semibold ${
                          isBalanced
                            ? 'border-emerald-200 bg-emerald-50 text-emerald-700'
                            : 'border-rose-200 bg-rose-50 text-rose-700'
                        }`}
                      >
                        <CheckCircle2 className="h-3 w-3" />
                        {isBalanced ? 'Balanced (D == C)' : 'Unbalanced'}
                      </span>
                    )}
                  </div>

                  {ledger.length === 0 ? (
                    <p className="rounded-xl border border-slate-200 bg-slate-50 px-4 py-3 text-xs text-slate-500">
                      No ledger entries committed for this transaction (e.g. failed or held for review).
                    </p>
                  ) : (
                    <div className="overflow-x-auto rounded-xl border border-slate-200">
                      <table className="w-full text-left text-xs">
                        <thead className="border-b border-slate-200 bg-slate-50 uppercase tracking-wider text-slate-500">
                          <tr>
                            <th className="px-3 py-2">Type</th>
                            <th className="px-3 py-2">Amount</th>
                            <th className="px-3 py-2">Balance After</th>
                            <th className="px-3 py-2">Description</th>
                          </tr>
                        </thead>
                        <tbody className="divide-y divide-slate-100">
                          {ledger.map((entry) => (
                            <tr key={entry.id}>
                              <td className="px-3 py-2">
                                <span
                                  className={`rounded-md px-2 py-0.5 font-semibold ${
                                    entry.entryType === 'DEBIT'
                                      ? 'bg-rose-50 text-rose-700'
                                      : 'bg-emerald-50 text-emerald-700'
                                  }`}
                                >
                                  {entry.entryType}
                                </span>
                              </td>
                              <td className="px-3 py-2 font-mono font-semibold text-slate-900">
                                {formatInr(entry.amount)}
                              </td>
                              <td className="px-3 py-2 font-mono text-slate-600">
                                {formatInr(entry.balanceAfter)}
                              </td>
                              <td className="px-3 py-2 text-slate-600">{entry.description || '—'}</td>
                            </tr>
                          ))}
                        </tbody>
                        <tfoot className="border-t border-slate-200 bg-slate-50 font-semibold text-slate-700">
                          <tr>
                            <td colSpan={4} className="px-3 py-2 text-[11px]">
                              Total Debits: {formatInr((totalDebitPaise / 100).toFixed(2))} &nbsp;|&nbsp; Total Credits:{' '}
                              {formatInr((totalCreditPaise / 100).toFixed(2))}
                            </td>
                          </tr>
                        </tfoot>
                      </table>
                    </div>
                  )}
                </div>
              )}

              {reverseFeedback && (
                <div
                  className={`rounded-xl border px-3.5 py-2.5 text-xs ${
                    reverseFeedback.kind === 'ok'
                      ? 'border-emerald-200 bg-emerald-50 text-emerald-800'
                      : 'border-rose-200 bg-rose-50 text-rose-700'
                  }`}
                >
                  {reverseFeedback.text}
                </div>
              )}

              {canAdminReverse && (
                <form
                  onSubmit={handleReverse}
                  className="space-y-2 rounded-xl border border-rose-200 bg-rose-50/50 p-4"
                >
                  <p className="inline-flex items-center gap-1.5 text-xs font-bold text-rose-800">
                    <RotateCcw className="h-3.5 w-3.5" /> Admin Full Compensating Reversal
                  </p>
                  <div className="flex flex-col gap-2 sm:flex-row">
                    <input
                      required
                      minLength={3}
                      value={reverseReason}
                      onChange={(e) => setReverseReason(e.target.value)}
                      placeholder="Mandatory reversal reason (e.g. Disputed duplicate payment)"
                      className="lx-input flex-1 !py-2 text-xs"
                    />
                    <button
                      type="submit"
                      disabled={reversing}
                      className="inline-flex shrink-0 items-center justify-center gap-1.5 rounded-xl bg-rose-600 px-3.5 py-2 text-xs font-semibold text-white hover:bg-rose-700 disabled:opacity-50"
                    >
                      <RotateCcw className="h-3.5 w-3.5" />
                      {reversing ? 'Reversing...' : 'Reverse'}
                    </button>
                  </div>
                </form>
              )}
            </>
          ) : null}
        </div>
      </div>
    </div>
  );
}
