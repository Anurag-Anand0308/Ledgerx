import { useState } from 'react';
import { Link } from 'react-router-dom';
import { CheckCircle2, KeyRound, Mail, Wallet } from 'lucide-react';
import { api, extractApiError } from '../lib/api';
import { Footer } from '../components/Footer';

export function ForgotPasswordPage() {
  const [step, setStep] = useState('request'); // 'request' | 'confirm' | 'done'
  const [email, setEmail] = useState('');
  const [token, setToken] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const [error, setError] = useState('');

  const handleRequest = async (e) => {
    e.preventDefault();
    setError('');
    setMessage('');
    setBusy(true);
    try {
      await api.post('/auth/password-reset/request', { email: email.trim() });
      setMessage(
        'If an account exists for that email, a single-use reset token has been dispatched (in local dev, check the backend console log).'
      );
      setStep('confirm');
    } catch (err) {
      setError(extractApiError(err));
    } finally {
      setBusy(false);
    }
  };

  const handleConfirm = async (e) => {
    e.preventDefault();
    setError('');
    setMessage('');
    setBusy(true);
    try {
      await api.post('/auth/password-reset/confirm', {
        token: token.trim(),
        newPassword,
      });
      setStep('done');
    } catch (err) {
      setError(extractApiError(err));
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="flex min-h-screen flex-col bg-slate-50">
      <div className="flex flex-1 items-center justify-center px-4 py-10">
        <div className="w-full max-w-md">
          <div className="mb-8 text-center">
            <div className="mx-auto mb-3 flex h-12 w-12 items-center justify-center rounded-2xl bg-blue-600 shadow-sm">
              <Wallet className="h-6 w-6 text-white" />
            </div>
            <h1 className="text-2xl font-bold tracking-tight text-slate-900">Reset your password</h1>
            <p className="mt-1 text-sm text-slate-500">
              Single-use token reset. Active sessions are revoked on completion.
            </p>
          </div>

          <div className="lx-card space-y-5 p-6">
            {error && (
              <div className="rounded-xl border border-rose-200 bg-rose-50 px-3.5 py-2.5 text-sm text-rose-700">
                {error}
              </div>
            )}
            {message && step !== 'done' && (
              <div className="rounded-xl border border-blue-200 bg-blue-50 px-3.5 py-2.5 text-xs text-blue-800">
                {message}
              </div>
            )}

            {step === 'request' && (
              <form onSubmit={handleRequest} className="space-y-4">
                <div>
                  <label className="lx-label" htmlFor="reset-email">
                    Account Email
                  </label>
                  <div className="relative">
                    <Mail className="pointer-events-none absolute left-3 top-3 h-4 w-4 text-slate-400" />
                    <input
                      id="reset-email"
                      type="email"
                      required
                      value={email}
                      onChange={(e) => setEmail(e.target.value)}
                      placeholder="you@example.com"
                      className="lx-input pl-10"
                    />
                  </div>
                </div>
                <button type="submit" disabled={busy} className="lx-btn-primary w-full">
                  {busy ? 'Sending request...' : 'Request Reset Token'}
                </button>
                <button
                  type="button"
                  onClick={() => setStep('confirm')}
                  className="w-full text-center text-xs font-medium text-blue-600 hover:text-blue-700"
                >
                  Already have a reset token?
                </button>
              </form>
            )}

            {step === 'confirm' && (
              <form onSubmit={handleConfirm} className="space-y-4">
                <div>
                  <label className="lx-label" htmlFor="reset-token">
                    Reset Token
                  </label>
                  <div className="relative">
                    <KeyRound className="pointer-events-none absolute left-3 top-3 h-4 w-4 text-slate-400" />
                    <input
                      id="reset-token"
                      required
                      value={token}
                      onChange={(e) => setToken(e.target.value)}
                      placeholder="Paste single-use reset token"
                      className="lx-input pl-10 font-mono text-xs"
                    />
                  </div>
                </div>
                <div>
                  <label className="lx-label" htmlFor="reset-new-pw">
                    New Password (10–72 chars)
                  </label>
                  <input
                    id="reset-new-pw"
                    type="password"
                    required
                    minLength={10}
                    maxLength={72}
                    value={newPassword}
                    onChange={(e) => setNewPassword(e.target.value)}
                    placeholder="Minimum 10 characters"
                    className="lx-input"
                  />
                </div>
                <button type="submit" disabled={busy} className="lx-btn-primary w-full">
                  {busy ? 'Resetting password...' : 'Confirm Password Reset'}
                </button>
                <button
                  type="button"
                  onClick={() => setStep('request')}
                  className="w-full text-center text-xs text-slate-500 hover:text-slate-700"
                >
                  Request a new token
                </button>
              </form>
            )}

            {step === 'done' && (
              <div className="space-y-4 text-center">
                <CheckCircle2 className="mx-auto h-10 w-10 text-emerald-600" />
                <p className="text-sm font-medium text-slate-900">
                  Your password has been updated and all prior sessions were revoked.
                </p>
                <Link to="/login" className="lx-btn-primary w-full">
                  Return to Sign In
                </Link>
              </div>
            )}

            {step !== 'done' && (
              <p className="text-center text-sm text-slate-500">
                Remembered it?{' '}
                <Link to="/login" className="font-semibold text-blue-600 hover:text-blue-700">
                  Back to Sign In
                </Link>
              </p>
            )}
          </div>
        </div>
      </div>
      <Footer />
    </div>
  );
}
