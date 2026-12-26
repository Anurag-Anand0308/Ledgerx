import { useCallback, useEffect, useState } from 'react';
import {
  CheckCircle2,
  Copy,
  Eye,
  EyeOff,
  Lock,
  Save,
  Store,
  UserCircle2,
  Wallet,
} from 'lucide-react';
import { api, extractApiError } from '../lib/api';
import { formatIst } from '../lib/format';
import { useAuth } from '../context/AuthContext';
import { StatusBadge } from '../components/StatusBadge';

function maskMobile(mobile) {
  if (!mobile) return '—';
  const str = String(mobile);
  if (str.length <= 4) return '••••';
  return `${'•'.repeat(str.length - 4)}${str.slice(-4)}`;
}

export function ProfilePage() {
  const { user, updateFullName } = useAuth();
  const [profile, setProfile] = useState(null);
  const [wallet, setWallet] = useState(null);
  const [merchant, setMerchant] = useState(null);
  const [fullNameInput, setFullNameInput] = useState('');
  const [showMobile, setShowMobile] = useState(false);

  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [banner, setBanner] = useState(null); // { kind: 'ok' | 'err', text }

  const loadProfile = useCallback(async () => {
    setLoading(true);
    try {
      const meRes = await api.get('/users/me');
      setProfile(meRes.data);
      setFullNameInput(meRes.data.fullName || '');

      if (meRes.data.role === 'CUSTOMER' || meRes.data.role === 'MERCHANT') {
        const wRes = await api.get('/wallets/me');
        setWallet(wRes.data);
      } else {
        setWallet(null);
      }

      if (meRes.data.role === 'MERCHANT') {
        try {
          const mRes = await api.get('/merchants/me');
          setMerchant(mRes.data);
        } catch (err) {
          if (err.response?.status === 404) {
            setMerchant(null);
          } else {
            throw err;
          }
        }
      } else {
        setMerchant(null);
      }
    } catch (err) {
      setBanner({ kind: 'err', text: extractApiError(err) });
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadProfile();
  }, [loadProfile]);

  const trimmedName = fullNameInput.trim();
  const nameChanged = profile && trimmedName !== (profile.fullName || '').trim();
  const nameValid = trimmedName.length >= 2 && trimmedName.length <= 120;

  const handleSaveName = async (e) => {
    e.preventDefault();
    if (!nameValid || !nameChanged) return;
    setBanner(null);
    setSaving(true);
    try {
      const res = await api.patch('/users/me', { fullName: trimmedName });
      setProfile(res.data);
      setFullNameInput(res.data.fullName);
      updateFullName(res.data.fullName);
      setBanner({ kind: 'ok', text: 'Display name updated successfully.' });
    } catch (err) {
      setBanner({ kind: 'err', text: extractApiError(err) });
    } finally {
      setSaving(false);
    }
  };

  const handleCopy = (value, label) => {
    if (value && navigator.clipboard) {
      navigator.clipboard.writeText(value);
      setBanner({ kind: 'ok', text: `Copied ${label}: ${value}` });
    }
  };

  if (loading) {
    return (
      <div className="lx-card p-8 text-center text-sm text-ivory-400">
        Loading your profile...
      </div>
    );
  }

  return (
    <div className="mx-auto max-w-4xl space-y-6">
      <div>
        <h1 className="text-2xl font-bold tracking-tight text-ivory-50">Profile & Account Details</h1>
        <p className="mt-1 text-sm text-ivory-400">
          View your account information and update your display name. Private security credentials and internal identifiers are never shown here.
        </p>
      </div>

      {banner && (
        <div
          className={`flex items-center gap-2 rounded-xl border px-4 py-3 text-sm ${
            banner.kind === 'ok'
              ? 'border-emerald-500/40 bg-emerald-500/10 text-emerald-200'
              : 'border-rose-500/40 bg-rose-500/10 text-rose-200'
          }`}
        >
          {banner.kind === 'ok' && <CheckCircle2 className="h-4 w-4 shrink-0" />}
          <span>{banner.text}</span>
        </div>
      )}

      {/* Personal Information + Editable Display Name */}
      <div className="lx-card p-6">
        <div className="flex flex-wrap items-start justify-between gap-4 border-b border-obsidian-700 pb-5">
          <div className="flex items-center gap-3.5">
            <div className="flex h-12 w-12 items-center justify-center rounded-2xl bg-gold-500/15 ring-1 ring-gold-500/35">
              <UserCircle2 className="h-7 w-7 text-gold-500" />
            </div>
            <div>
              <h2 className="text-lg font-semibold text-ivory-50">{profile?.fullName || user?.fullName}</h2>
              <p className="text-xs text-ivory-400">{profile?.email}</p>
            </div>
          </div>
          <div className="flex items-center gap-2">
            <StatusBadge status={profile?.role} />
            <StatusBadge status={profile?.status} />
          </div>
        </div>

        <form onSubmit={handleSaveName} className="mt-5 grid gap-4 sm:grid-cols-2">
          <div className="sm:col-span-2">
            <label htmlFor="profile-full-name" className="lx-label">
              Full Name (Editable)
            </label>
            <div className="flex flex-col gap-2 sm:flex-row">
              <input
                id="profile-full-name"
                type="text"
                required
                minLength={2}
                maxLength={120}
                value={fullNameInput}
                onChange={(e) => setFullNameInput(e.target.value)}
                className="lx-input flex-1"
                placeholder="Enter your full name"
              />
              <button
                type="submit"
                disabled={saving || !nameChanged || !nameValid}
                className="lx-btn-primary shrink-0 disabled:cursor-not-allowed disabled:opacity-50"
              >
                <Save className="h-4 w-4" />
                {saving ? 'Saving...' : 'Save Name'}
              </button>
            </div>
            {!nameValid && (
              <p className="mt-1 text-xs text-rose-300">Name must be between 2 and 120 characters.</p>
            )}
          </div>

          <div className="rounded-xl border border-obsidian-700 bg-obsidian-900 p-4">
            <p className="text-[11px] font-medium uppercase tracking-wider text-ivory-500">Email Address</p>
            <p className="mt-1 text-sm font-medium text-ivory-50">{profile?.email || '—'}</p>
            <p className="mt-1 text-[11px] text-ivory-600">Read-only login identifier</p>
          </div>

          <div className="rounded-xl border border-obsidian-700 bg-obsidian-900 p-4">
            <div className="flex items-center justify-between">
              <p className="text-[11px] font-medium uppercase tracking-wider text-ivory-500">Mobile Number</p>
              <button
                type="button"
                onClick={() => setShowMobile((prev) => !prev)}
                className="inline-flex items-center gap-1 text-[11px] text-gold-500 hover:text-gold-400"
              >
                {showMobile ? <EyeOff className="h-3.5 w-3.5" /> : <Eye className="h-3.5 w-3.5" />}
                {showMobile ? 'Hide' : 'Reveal'}
              </button>
            </div>
            <p className="mt-1 font-mono text-sm font-medium text-ivory-50">
              {showMobile ? profile?.mobileNumber || '—' : maskMobile(profile?.mobileNumber)}
            </p>
            <p className="mt-1 text-[11px] text-ivory-600">Masked by default for privacy</p>
          </div>

          <div className="rounded-xl border border-obsidian-700 bg-obsidian-900 p-4">
            <p className="text-[11px] font-medium uppercase tracking-wider text-ivory-500">Member Since</p>
            <p className="mt-1 text-sm font-medium text-ivory-50">{formatIst(profile?.createdAt)}</p>
          </div>

          <div className="rounded-xl border border-obsidian-700 bg-obsidian-900 p-4">
            <p className="text-[11px] font-medium uppercase tracking-wider text-ivory-500">Account Role & Status</p>
            <div className="mt-1.5 flex items-center gap-2">
              <StatusBadge status={profile?.role} />
              <StatusBadge status={profile?.status} />
            </div>
          </div>
        </form>
      </div>

      {/* Wallet Metadata (Customers & Merchants only; no private internal IDs) */}
      {wallet && (
        <div className="lx-card p-6">
          <div className="mb-4 flex items-center justify-between">
            <h2 className="inline-flex items-center gap-2 text-lg font-semibold text-ivory-50">
              <Wallet className="h-5 w-5 text-gold-500" /> Linked Wallet
            </h2>
            <StatusBadge status={wallet.status} />
          </div>
          <div className="grid gap-4 sm:grid-cols-3">
            <div className="rounded-xl border border-obsidian-700 bg-obsidian-900 p-4 sm:col-span-2">
              <p className="text-[11px] font-medium uppercase tracking-wider text-ivory-500">Public Wallet Code</p>
              <div className="mt-1 flex items-center justify-between gap-2">
                <p className="font-mono text-sm font-medium text-gold-300">{wallet.walletCode}</p>
                <button
                  type="button"
                  onClick={() => handleCopy(wallet.walletCode, 'wallet code')}
                  className="rounded-lg p-1.5 text-ivory-400 hover:bg-obsidian-800 hover:text-gold-400"
                  title="Copy wallet code"
                >
                  <Copy className="h-4 w-4" />
                </button>
              </div>
            </div>
            <div className="rounded-xl border border-obsidian-700 bg-obsidian-900 p-4">
              <p className="text-[11px] font-medium uppercase tracking-wider text-ivory-500">Currency</p>
              <p className="mt-1 text-sm font-medium text-ivory-50">{wallet.currency}</p>
            </div>
            <div className="rounded-xl border border-obsidian-700 bg-obsidian-900 p-4">
              <p className="text-[11px] font-medium uppercase tracking-wider text-ivory-500">Wallet Created</p>
              <p className="mt-1 text-sm text-ivory-200">{formatIst(wallet.createdAt)}</p>
            </div>
            <div className="rounded-xl border border-obsidian-700 bg-obsidian-900 p-4 sm:col-span-2">
              <p className="text-[11px] font-medium uppercase tracking-wider text-ivory-500">Last Updated</p>
              <p className="mt-1 text-sm text-ivory-200">{formatIst(wallet.updatedAt)}</p>
            </div>
            {wallet.frozenReason && (
              <div className="rounded-xl border border-rose-500/30 bg-rose-500/10 p-4 text-xs text-rose-200 sm:col-span-3">
                Frozen reason: {wallet.frozenReason}
              </div>
            )}
          </div>
        </div>
      )}

      {/* Merchant Business Profile (Merchants only) */}
      {profile?.role === 'MERCHANT' && (
        <div className="lx-card p-6">
          <div className="mb-4 flex items-center justify-between">
            <h2 className="inline-flex items-center gap-2 text-lg font-semibold text-ivory-50">
              <Store className="h-5 w-5 text-gold-500" /> Merchant Profile
            </h2>
            {merchant && <StatusBadge status={merchant.approvalStatus} />}
          </div>
          {!merchant ? (
            <p className="text-sm text-ivory-400">
              Merchant onboarding has not been submitted yet. Complete it from the Merchant Console.
            </p>
          ) : (
            <div className="grid gap-4 sm:grid-cols-2">
              <div className="rounded-xl border border-obsidian-700 bg-obsidian-900 p-4">
                <p className="text-[11px] font-medium uppercase tracking-wider text-ivory-500">Business Name</p>
                <p className="mt-1 text-sm font-medium text-ivory-50">{merchant.businessName}</p>
              </div>
              <div className="rounded-xl border border-obsidian-700 bg-obsidian-900 p-4">
                <p className="text-[11px] font-medium uppercase tracking-wider text-ivory-500">Category</p>
                <p className="mt-1 text-sm font-medium text-ivory-50">{merchant.businessCategory}</p>
              </div>
              <div className="rounded-xl border border-obsidian-700 bg-obsidian-900 p-4">
                <p className="text-[11px] font-medium uppercase tracking-wider text-ivory-500">Merchant Code</p>
                <div className="mt-1 flex items-center justify-between gap-2">
                  <p className="font-mono text-sm font-medium text-gold-300">{merchant.merchantCode}</p>
                  <button
                    type="button"
                    onClick={() => handleCopy(merchant.merchantCode, 'merchant code')}
                    className="rounded-lg p-1.5 text-ivory-400 hover:bg-obsidian-800 hover:text-gold-400"
                    title="Copy merchant code"
                  >
                    <Copy className="h-4 w-4" />
                  </button>
                </div>
              </div>
              <div className="rounded-xl border border-obsidian-700 bg-obsidian-900 p-4">
                <p className="text-[11px] font-medium uppercase tracking-wider text-ivory-500">Approved At</p>
                <p className="mt-1 text-sm text-ivory-200">
                  {merchant.approvedAt ? formatIst(merchant.approvedAt) : 'Pending admin approval'}
                </p>
              </div>
            </div>
          )}
        </div>
      )}

      {/* Privacy Notice */}
      <div className="flex items-start gap-3 rounded-xl border border-obsidian-700 bg-obsidian-850/70 px-4 py-3 text-xs text-ivory-400">
        <Lock className="mt-0.5 h-4 w-4 shrink-0 text-gold-500" />
        <p>
          For your security, sensitive fields such as password hashes, active refresh tokens, login lockout counters, and internal database UUIDs are intentionally excluded from this page.
        </p>
      </div>
    </div>
  );
}
