import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { Wallet } from 'lucide-react';
import { useAuth } from '../context/AuthContext';
import { extractApiError } from '../lib/api';
import { Footer } from '../components/Footer';

export function RegisterPage() {
  const { register } = useAuth();
  const navigate = useNavigate();
  const [form, setForm] = useState({
    fullName: '',
    email: '',
    mobileNumber: '',
    password: '',
    accountType: 'CUSTOMER',
  });
  const [error, setError] = useState('');
  const [submitting, setSubmitting] = useState(false);

  const update = (field) => (e) => setForm((prev) => ({ ...prev, [field]: e.target.value }));

  const handleSubmit = async (e) => {
    e.preventDefault();
    setError('');
    setSubmitting(true);
    try {
      const data = await register(form);
      navigate(data.role === 'MERCHANT' ? '/merchant' : '/dashboard', { replace: true });
    } catch (err) {
      setError(extractApiError(err));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="flex min-h-screen flex-col bg-slate-950">
      <div className="flex flex-1 items-center justify-center px-4 py-10">
      <div className="w-full max-w-md">
        <div className="mb-6 text-center">
          <div className="mx-auto mb-3 flex h-12 w-12 items-center justify-center rounded-2xl bg-emerald-500/15 ring-1 ring-emerald-500/40">
            <Wallet className="h-6 w-6 text-emerald-400" />
          </div>
          <h1 className="text-2xl font-bold tracking-tight text-white">Create your LedgerX account</h1>
          <p className="mt-1 text-sm text-slate-400">Your INR wallet is provisioned automatically.</p>
        </div>

        <form onSubmit={handleSubmit} className="lx-card space-y-4 p-6">
          {error && (
            <div className="rounded-xl border border-rose-500/40 bg-rose-500/10 px-3.5 py-2.5 text-sm text-rose-300">
              {error}
            </div>
          )}

          <div>
            <label className="lx-label">Account Type</label>
            <div className="grid grid-cols-2 gap-2">
              {['CUSTOMER', 'MERCHANT'].map((type) => (
                <button
                  key={type}
                  type="button"
                  onClick={() => setForm((p) => ({ ...p, accountType: type }))}
                  className={`rounded-xl border px-3 py-2 text-sm font-medium transition ${
                    form.accountType === type
                      ? 'border-emerald-500 bg-emerald-500/15 text-emerald-300'
                      : 'border-slate-700 bg-slate-950 text-slate-400 hover:border-slate-600'
                  }`}
                >
                  {type === 'CUSTOMER' ? 'Customer' : 'Merchant'}
                </button>
              ))}
            </div>
          </div>

          <div>
            <label className="lx-label" htmlFor="fullName">Full Name</label>
            <input
              id="fullName"
              required
              minLength={2}
              value={form.fullName}
              onChange={update('fullName')}
              placeholder="Aarav Sharma"
              className="lx-input"
            />
          </div>

          <div>
            <label className="lx-label" htmlFor="reg-email">Email</label>
            <input
              id="reg-email"
              type="email"
              required
              value={form.email}
              onChange={update('email')}
              placeholder="aarav@example.com"
              className="lx-input"
            />
          </div>

          <div>
            <label className="lx-label" htmlFor="mobile">Mobile Number (10 digits)</label>
            <input
              id="mobile"
              required
              pattern="[6-9][0-9]{9}"
              value={form.mobileNumber}
              onChange={update('mobileNumber')}
              placeholder="9876543210"
              className="lx-input"
            />
          </div>

          <div>
            <label className="lx-label" htmlFor="reg-password">Password (10–72 chars)</label>
            <input
              id="reg-password"
              type="password"
              required
              minLength={10}
              maxLength={72}
              value={form.password}
              onChange={update('password')}
              placeholder="Minimum 10 characters"
              className="lx-input"
            />
          </div>

          <button type="submit" disabled={submitting} className="lx-btn-primary w-full">
            {submitting ? 'Creating account...' : 'Create Account'}
          </button>

          <p className="text-center text-sm text-slate-400">
            Already registered?{' '}
            <Link to="/login" className="font-medium text-emerald-400 hover:text-emerald-300">
              Sign in
            </Link>
          </p>
        </form>
      </div>
      </div>
      <Footer />
    </div>
  );
}
