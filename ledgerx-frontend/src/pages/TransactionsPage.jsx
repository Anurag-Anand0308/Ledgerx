import { useCallback, useEffect, useState } from 'react';
import { Download, History, RotateCcw } from 'lucide-react';
import { api, extractApiError } from '../lib/api';
import { formatIst, getSignedAmountDisplay, getTransactionHeadline } from '../lib/format';
import { StatusBadge } from '../components/StatusBadge';
import { TransactionDetailModal } from '../components/TransactionDetailModal';

const EMPTY_FILTERS = {
  type: '',
  status: '',
  reference: '',
  fromDate: '',
  toDate: '',
  minAmount: '',
  maxAmount: '',
};

export function TransactionsPage() {
  const [wallet, setWallet] = useState(null);
  const [txPage, setTxPage] = useState({ content: [], page: 0, totalPages: 1, totalElements: 0, last: true });
  const [filters, setFilters] = useState(EMPTY_FILTERS);
  const [page, setPage] = useState(0);
  const [selectedRef, setSelectedRef] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  const buildTxParams = useCallback(() => {
    const params = {};
    if (filters.type) params.type = filters.type;
    if (filters.status) params.status = filters.status;
    if (filters.reference.trim()) params.reference = filters.reference.trim();
    if (filters.fromDate) params.fromDate = new Date(`${filters.fromDate}T00:00:00+05:30`).toISOString();
    if (filters.toDate) params.toDate = new Date(`${filters.toDate}T23:59:59.999+05:30`).toISOString();
    if (filters.minAmount !== '') params.minAmount = filters.minAmount;
    if (filters.maxAmount !== '') params.maxAmount = filters.maxAmount;
    return params;
  }, [filters]);

  const loadData = useCallback(async () => {
    setLoading(true);
    setError('');
    try {
      const [wRes, txRes] = await Promise.all([
        wallet ? Promise.resolve({ data: wallet }) : api.get('/wallets/me'),
        api.get('/transactions', { params: { page, size: 15, ...buildTxParams() } }),
      ]);
      if (!wallet) setWallet(wRes.data);
      setTxPage(txRes.data);
    } catch (err) {
      setError(extractApiError(err));
    } finally {
      setLoading(false);
    }
  }, [page, buildTxParams, wallet]);

  useEffect(() => {
    loadData();
  }, [loadData]);

  const updateFilter = (key, value) => {
    setPage(0);
    setFilters((prev) => ({ ...prev, [key]: value }));
  };

  const hasActiveFilters = Object.values(filters).some((v) => v !== '');

  const handleClearFilters = () => {
    setPage(0);
    setFilters(EMPTY_FILTERS);
  };

  const handleExportCsv = async () => {
    setError('');
    try {
      const exportParams = { format: 'csv', ...buildTxParams() };
      delete exportParams.reference;
      const res = await api.get('/transactions/export', { params: exportParams, responseType: 'blob' });
      const url = window.URL.createObjectURL(new Blob([res.data], { type: 'text/csv;charset=utf-8;' }));
      const a = document.createElement('a');
      a.href = url;
      a.download = 'ledgerx-statement.csv';
      a.click();
      window.URL.revokeObjectURL(url);
    } catch (err) {
      setError(extractApiError(err));
    }
  };

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="inline-flex items-center gap-2.5 text-2xl font-bold tracking-tight text-slate-900">
            <History className="h-6 w-6 text-blue-600" />
            Transaction History
          </h1>
          <p className="mt-1 text-sm text-slate-500">
            {txPage.totalElements} matching {txPage.totalElements === 1 ? 'record' : 'records'} · Click any row to view its receipt.
          </p>
        </div>
        <div className="flex gap-2">
          {hasActiveFilters && (
            <button onClick={handleClearFilters} className="lx-btn-secondary !py-2 text-xs">
              <RotateCcw className="h-3.5 w-3.5" /> Clear Filters
            </button>
          )}
          <button onClick={handleExportCsv} className="lx-btn-primary !py-2 text-xs">
            <Download className="h-3.5 w-3.5" /> Export CSV
          </button>
        </div>
      </div>

      {error && (
        <div className="rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
          {error}
        </div>
      )}

      <div className="lx-card p-6">
        <div className="mb-5 grid gap-3 rounded-xl border border-slate-200 bg-slate-50/70 p-4 sm:grid-cols-2 lg:grid-cols-4">
          <div className="sm:col-span-2 lg:col-span-1">
            <label className="lx-label !mb-1 !text-[10px]">Reference ID</label>
            <input
              value={filters.reference}
              onChange={(e) => updateFilter('reference', e.target.value)}
              placeholder="LDX-TX-..."
              className="lx-input !py-1.5 font-mono text-xs"
            />
          </div>
          <div>
            <label className="lx-label !mb-1 !text-[10px]">Type</label>
            <select
              value={filters.type}
              onChange={(e) => updateFilter('type', e.target.value)}
              className="lx-input !py-1.5 text-xs"
            >
              <option value="">All Types</option>
              <option value="DEPOSIT">Deposit</option>
              <option value="WITHDRAWAL">Withdrawal</option>
              <option value="P2P_TRANSFER">P2P Transfer</option>
              <option value="MERCHANT_PAYMENT">Merchant Payment</option>
              <option value="REFUND">Refund</option>
              <option value="REVERSAL">Reversal</option>
            </select>
          </div>
          <div>
            <label className="lx-label !mb-1 !text-[10px]">Status</label>
            <select
              value={filters.status}
              onChange={(e) => updateFilter('status', e.target.value)}
              className="lx-input !py-1.5 text-xs"
            >
              <option value="">All Statuses</option>
              <option value="SUCCESS">Success</option>
              <option value="FAILED">Failed</option>
              <option value="PENDING_REVIEW">Pending Review</option>
              <option value="REVERSED">Reversed</option>
            </select>
          </div>
          <div className="grid grid-cols-2 gap-2">
            <div>
              <label className="lx-label !mb-1 !text-[10px]">Min INR</label>
              <input
                type="number"
                min="0"
                step="0.01"
                placeholder="0"
                value={filters.minAmount}
                onChange={(e) => updateFilter('minAmount', e.target.value)}
                className="lx-input !py-1.5 text-xs"
              />
            </div>
            <div>
              <label className="lx-label !mb-1 !text-[10px]">Max INR</label>
              <input
                type="number"
                min="0"
                step="0.01"
                placeholder="50000"
                value={filters.maxAmount}
                onChange={(e) => updateFilter('maxAmount', e.target.value)}
                className="lx-input !py-1.5 text-xs"
              />
            </div>
          </div>
          <div>
            <label className="lx-label !mb-1 !text-[10px]">From Date (IST)</label>
            <input
              type="date"
              value={filters.fromDate}
              onChange={(e) => updateFilter('fromDate', e.target.value)}
              className="lx-input !py-1.5 text-xs"
            />
          </div>
          <div>
            <label className="lx-label !mb-1 !text-[10px]">To Date (IST)</label>
            <input
              type="date"
              value={filters.toDate}
              onChange={(e) => updateFilter('toDate', e.target.value)}
              className="lx-input !py-1.5 text-xs"
            />
          </div>
        </div>

        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm">
            <thead className="border-b border-slate-200 text-xs uppercase tracking-wider text-slate-500">
              <tr>
                <th className="py-2.5 pr-3">Transaction</th>
                <th className="py-2.5 pr-3">Amount</th>
                <th className="py-2.5 pr-3">Status</th>
                <th className="py-2.5">Date (IST)</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {loading ? (
                <tr>
                  <td colSpan={4} className="py-10 text-center text-sm text-slate-400">
                    Loading transactions...
                  </td>
                </tr>
              ) : txPage.content.length === 0 ? (
                <tr>
                  <td colSpan={4} className="py-10 text-center text-sm text-slate-400">
                    No transactions match your filters.
                  </td>
                </tr>
              ) : (
                txPage.content.map((tx) => {
                  const amt = getSignedAmountDisplay(tx, wallet?.walletCode);
                  const headline = getTransactionHeadline(tx, wallet?.walletCode);
                  return (
                    <tr
                      key={tx.reference}
                      onClick={() => setSelectedRef(tx.reference)}
                      className="cursor-pointer hover:bg-blue-50/50"
                      title="Click to view receipt"
                    >
                      <td className="py-3 pr-3">
                        <p className="text-sm font-semibold text-slate-900">{headline}</p>
                        {tx.description && (
                          <p className="text-xs text-slate-600">{tx.description}</p>
                        )}
                        <p className="mt-0.5 font-mono text-[11px] text-slate-400">{tx.reference}</p>
                      </td>
                      <td className={`py-3 pr-3 font-semibold tabular-nums whitespace-nowrap ${amt.className}`}>
                        {amt.text}
                      </td>
                      <td className="py-3 pr-3">
                        <StatusBadge status={tx.status} />
                      </td>
                      <td className="py-3 text-xs text-slate-500 whitespace-nowrap">
                        {formatIst(tx.createdAt)}
                      </td>
                    </tr>
                  );
                })
              )}
            </tbody>
          </table>
        </div>

        <div className="mt-4 flex items-center justify-between text-xs text-slate-500">
          <span>
            Page {txPage.page + 1} of {Math.max(1, txPage.totalPages)}
          </span>
          <div className="flex gap-2">
            <button
              disabled={page <= 0}
              onClick={() => setPage((p) => p - 1)}
              className="lx-btn-secondary !px-3 !py-1.5 text-xs"
            >
              Prev
            </button>
            <button
              disabled={txPage.last || page + 1 >= txPage.totalPages}
              onClick={() => setPage((p) => p + 1)}
              className="lx-btn-secondary !px-3 !py-1.5 text-xs"
            >
              Next
            </button>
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
