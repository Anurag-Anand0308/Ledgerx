import { Link } from 'react-router-dom';
import {
  ArrowRight,
  Bell,
  BookOpen,
  CheckCircle2,
  Lock,
  QrCode,
  RotateCcw,
  Send,
  ShieldCheck,
  Store,
  UserCheck,
  Wallet,
} from 'lucide-react';
import { useAuth } from '../context/AuthContext';
import { Footer } from '../components/Footer';

function homeForRole(role) {
  if (role === 'MERCHANT') return '/merchant';
  if (role === 'ADMIN') return '/admin';
  return '/dashboard';
}

const FEATURES = [
  {
    icon: Send,
    title: 'Instant P2P Transfers',
    description:
      'Find recipients by email, mobile, or wallet code with masked previews and atomic debit/credit execution.',
  },
  {
    icon: QrCode,
    title: 'Merchant QR Payments',
    description:
      'Generate single-use or multi-use opaque QR payment tokens with server-side amount verification and expiry.',
  },
  {
    icon: BookOpen,
    title: 'Double-Entry Ledger',
    description:
      'Every completed transaction writes immutable, append-only ledger entries enforcing total debits equal credits.',
  },
  {
    icon: RotateCcw,
    title: 'Refunds & Reversals',
    description:
      'Full and partial merchant refunds plus admin compensating reversals protected against concurrent over-refunds.',
  },
  {
    icon: ShieldCheck,
    title: 'Fraud Rules & Reconciliation',
    description:
      'Configurable limits, rolling 24h caps, velocity review queues, and read-only balance-vs-ledger reconciliation.',
  },
  {
    icon: Bell,
    title: 'Async Event Notifications',
    description:
      'Transactional Outbox pattern backed by Apache Kafka delivers idempotent in-app alerts without blocking payments.',
  },
];

const ROLES = [
  {
    icon: Wallet,
    role: 'Customer',
    points: [
      'Deposit & withdraw simulated INR funds',
      'Send P2P transfers with live recipient check',
      'Pay merchants via QR tokens & download CSV statements',
    ],
  },
  {
    icon: Store,
    role: 'Merchant',
    points: [
      'Submit business profile for admin approval',
      'Create, share, and cancel QR payment requests',
      'Issue full or partial refunds & withdraw settlements',
    ],
  },
  {
    icon: UserCheck,
    role: 'Administrator',
    points: [
      'Monitor platform transactions & inspect ledger lines',
      'Approve merchants, freeze wallets & review fraud alerts',
      'Run reconciliation & audit immutable JSONB logs',
    ],
  },
];

const STACK = [
  'Java 25',
  'Spring Boot 4.2',
  'PostgreSQL 16',
  'React + Vite',
  'Tailwind CSS',
  'Apache Kafka',
  'Redis 7',
  'Docker',
];

export function LandingPage() {
  const { user, bootstrapping } = useAuth();
  const dashboardPath = user ? homeForRole(user.role) : '/dashboard';

  return (
    <div className="flex min-h-screen flex-col bg-slate-50 text-slate-900">
      {/* Public Navbar */}
      <header className="sticky top-0 z-30 border-b border-slate-200 bg-white/95 backdrop-blur">
        <div className="mx-auto flex max-w-7xl items-center justify-between px-4 py-3.5 sm:px-6">
          <Link to="/" className="flex items-center gap-2.5">
            <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-blue-600 shadow-sm">
              <Wallet className="h-5 w-5 text-white" />
            </div>
            <div>
              <p className="text-base font-bold tracking-tight text-slate-900">LedgerX</p>
              <p className="text-[10px] font-medium uppercase tracking-widest text-slate-500">
                INR Simulated Wallet
              </p>
            </div>
          </Link>

          <div className="flex items-center gap-2.5">
            {!bootstrapping && user ? (
              <Link to={dashboardPath} className="lx-btn-primary !py-2">
                Open Dashboard <ArrowRight className="h-4 w-4" />
              </Link>
            ) : (
              <>
                <Link to="/login" className="lx-btn-secondary !py-2">
                  Sign In
                </Link>
                <Link to="/register" className="lx-btn-primary !py-2">
                  Get Started
                </Link>
              </>
            )}
          </div>
        </div>
      </header>

      <main className="flex-1">
        {/* Hero */}
        <section className="border-b border-slate-200 bg-white">
          <div className="mx-auto grid max-w-7xl items-center gap-10 px-4 py-16 sm:px-6 lg:grid-cols-12 lg:py-24">
            <div className="lg:col-span-7">
              <div className="mb-4 inline-flex items-center gap-2 rounded-full border border-blue-200 bg-blue-50 px-3 py-1 text-xs font-semibold text-blue-700">
                <Lock className="h-3.5 w-3.5" />
                Double-entry accounting · Idempotent APIs · INR (Simulated)
              </div>
              <h1 className="text-4xl font-bold tracking-tight text-slate-900 sm:text-5xl">
                A digital wallet engineered for{' '}
                <span className="text-blue-600">financial consistency</span>.
              </h1>
              <p className="mt-5 max-w-2xl text-base leading-relaxed text-slate-600 sm:text-lg">
                LedgerX is a production-inspired payment platform where customers, merchants, and
                administrators can deposit simulated INR, transfer funds atomically, process QR
                payments, issue refunds, and verify every rupee against an immutable ledger.
              </p>

              <div className="mt-8 flex flex-wrap gap-3">
                {!bootstrapping && user ? (
                  <Link to={dashboardPath} className="lx-btn-primary !px-6 !py-3 text-base">
                    Go to Dashboard <ArrowRight className="h-4 w-4" />
                  </Link>
                ) : (
                  <>
                    <Link to="/register" className="lx-btn-primary !px-6 !py-3 text-base">
                      Create Free Account <ArrowRight className="h-4 w-4" />
                    </Link>
                    <Link to="/login" className="lx-btn-secondary !px-6 !py-3 text-base">
                      Sign In
                    </Link>
                  </>
                )}
              </div>
            </div>

            {/* Visual Preview Card */}
            <div className="lg:col-span-5">
              <div className="rounded-2xl border border-slate-200 bg-slate-50 p-5 shadow-md">
                <div className="rounded-xl bg-gradient-to-br from-blue-600 via-blue-700 to-slate-900 p-5 text-white shadow-sm">
                  <div className="flex items-center justify-between text-xs text-blue-100">
                    <span className="font-semibold uppercase tracking-wider">LedgerX Wallet</span>
                    <span className="rounded-full bg-white/15 px-2.5 py-0.5 font-medium">ACTIVE</span>
                  </div>
                  <p className="mt-4 text-3xl font-bold tabular-nums">₹10,000.00</p>
                  <p className="mt-1 font-mono text-xs text-blue-100/80">INR · Protected by DB CHECK ≥ 0</p>
                </div>

                <div className="mt-4 space-y-2.5">
                  <div className="flex items-center justify-between rounded-xl border border-slate-200 bg-white px-4 py-3 text-sm">
                    <div>
                      <p className="font-semibold text-slate-900">Deposit to Wallet</p>
                      <p className="text-xs text-slate-500">Initial simulated funding</p>
                    </div>
                    <span className="font-semibold tabular-nums text-emerald-600">+ ₹10,000.00</span>
                  </div>
                  <div className="flex items-center justify-between rounded-xl border border-slate-200 bg-white px-4 py-3 text-sm">
                    <div>
                      <p className="font-semibold text-slate-900">Sent to Priya Patel</p>
                      <p className="text-xs text-slate-500">Dinner split</p>
                    </div>
                    <span className="font-semibold tabular-nums text-rose-600">− ₹500.00</span>
                  </div>
                  <div className="flex items-center justify-center gap-1.5 rounded-xl border border-emerald-200 bg-emerald-50 py-2 text-xs font-semibold text-emerald-700">
                    <CheckCircle2 className="h-3.5 w-3.5" />
                    Reconciliation MATCHED · Total Debits = Total Credits
                  </div>
                </div>
              </div>
            </div>
          </div>
        </section>

        {/* Features */}
        <section className="mx-auto max-w-7xl px-4 py-16 sm:px-6">
          <div className="max-w-2xl">
            <p className="text-xs font-bold uppercase tracking-widest text-blue-600">
              Platform Features
            </p>
            <h2 className="mt-2 text-3xl font-bold tracking-tight text-slate-900">
              Everything you need in a modern payment system
            </h2>
          </div>

          <div className="mt-10 grid gap-5 sm:grid-cols-2 lg:grid-cols-3">
            {FEATURES.map(({ icon: Icon, title, description }) => (
              <div key={title} className="lx-card p-6 transition hover:border-blue-200 hover:shadow-md">
                <div className="mb-4 flex h-10 w-10 items-center justify-center rounded-xl bg-blue-50 text-blue-600">
                  <Icon className="h-5 w-5" />
                </div>
                <h3 className="text-base font-bold text-slate-900">{title}</h3>
                <p className="mt-2 text-sm leading-relaxed text-slate-600">{description}</p>
              </div>
            ))}
          </div>
        </section>

        {/* Roles */}
        <section className="border-y border-slate-200 bg-white">
          <div className="mx-auto max-w-7xl px-4 py-16 sm:px-6">
            <div className="max-w-2xl">
              <p className="text-xs font-bold uppercase tracking-widest text-blue-600">
                Role-Based Access
              </p>
              <h2 className="mt-2 text-3xl font-bold tracking-tight text-slate-900">
                Three tailored dashboards, one secure backend
              </h2>
            </div>

            <div className="mt-10 grid gap-6 md:grid-cols-3">
              {ROLES.map(({ icon: Icon, role, points }) => (
                <div key={role} className="rounded-2xl border border-slate-200 bg-slate-50 p-6">
                  <div className="flex items-center gap-3">
                    <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-blue-600 text-white shadow-sm">
                      <Icon className="h-5 w-5" />
                    </div>
                    <h3 className="text-lg font-bold text-slate-900">{role}</h3>
                  </div>
                  <ul className="mt-4 space-y-2.5 text-sm text-slate-600">
                    {points.map((pt) => (
                      <li key={pt} className="flex items-start gap-2">
                        <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0 text-emerald-600" />
                        <span>{pt}</span>
                      </li>
                    ))}
                  </ul>
                </div>
              ))}
            </div>
          </div>
        </section>

        {/* Tech Stack + CTA */}
        <section className="mx-auto max-w-7xl px-4 py-16 sm:px-6">
          <div className="flex flex-wrap items-center justify-center gap-2.5">
            {STACK.map((tech) => (
              <span
                key={tech}
                className="rounded-full border border-slate-200 bg-white px-3.5 py-1.5 text-xs font-semibold text-slate-700 shadow-xs"
              >
                {tech}
              </span>
            ))}
          </div>

          <div className="mt-12 rounded-2xl bg-gradient-to-br from-blue-600 via-blue-700 to-slate-900 px-6 py-12 text-center text-white shadow-md sm:px-12">
            <h2 className="text-2xl font-bold tracking-tight sm:text-3xl">
              Ready to explore LedgerX?
            </h2>
            <p className="mx-auto mt-3 max-w-xl text-sm text-blue-100 sm:text-base">
              Register as a Customer or Merchant to get an INR wallet provisioned instantly, or sign
              in to access your dashboard.
            </p>
            <div className="mt-7 flex flex-wrap justify-center gap-3">
              {!bootstrapping && user ? (
                <Link
                  to={dashboardPath}
                  className="inline-flex items-center gap-2 rounded-xl bg-white px-6 py-3 text-sm font-semibold text-blue-700 shadow-sm transition hover:bg-blue-50"
                >
                  Open Dashboard <ArrowRight className="h-4 w-4" />
                </Link>
              ) : (
                <>
                  <Link
                    to="/register"
                    className="inline-flex items-center gap-2 rounded-xl bg-white px-6 py-3 text-sm font-semibold text-blue-700 shadow-sm transition hover:bg-blue-50"
                  >
                    Create Account <ArrowRight className="h-4 w-4" />
                  </Link>
                  <Link
                    to="/login"
                    className="inline-flex items-center gap-2 rounded-xl border border-white/30 bg-white/10 px-6 py-3 text-sm font-semibold text-white transition hover:bg-white/20"
                  >
                    Sign In
                  </Link>
                </>
              )}
            </div>
          </div>
        </section>
      </main>

      <Footer />
    </div>
  );
}
