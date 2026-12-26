import { LogOut, ShieldCheck, Store, UserCircle2, Wallet } from 'lucide-react';
import { Link, NavLink, useNavigate } from 'react-router-dom';
import { useAuth } from '../context/AuthContext';
import { Footer } from './Footer';

export function AppLayout({ children }) {
  const { user, logout } = useAuth();
  const navigate = useNavigate();

  const handleLogout = async () => {
    await logout();
    navigate('/login');
  };

  const homeItem =
    user?.role === 'CUSTOMER'
      ? { to: '/dashboard', label: 'Wallet Dashboard', icon: Wallet }
      : user?.role === 'MERCHANT'
        ? { to: '/merchant', label: 'Merchant Console', icon: Store }
        : { to: '/admin', label: 'Admin Console', icon: ShieldCheck };

  const navItems = [homeItem, { to: '/profile', label: 'Profile', icon: UserCircle2 }];

  return (
    <div className="flex min-h-screen flex-col bg-slate-950 text-slate-100">
      <header className="sticky top-0 z-30 border-b border-slate-800/80 bg-slate-950/90 backdrop-blur">
        <div className="mx-auto flex max-w-7xl items-center justify-between px-4 py-3.5 sm:px-6">
          <div className="flex items-center gap-6">
            <div className="flex items-center gap-2.5">
              <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-emerald-500/15 ring-1 ring-emerald-500/40">
                <Wallet className="h-5 w-5 text-emerald-400" />
              </div>
              <div>
                <p className="text-base font-bold tracking-tight text-white">LedgerX</p>
                <p className="text-[10px] uppercase tracking-widest text-slate-400">INR Simulated Wallet</p>
              </div>
            </div>

            <nav className="hidden items-center gap-2 sm:flex">
              {navItems.map(({ to, label, icon: Icon }) => (
                <NavLink
                  key={to}
                  to={to}
                  className={({ isActive }) =>
                    `inline-flex items-center gap-2 rounded-lg px-3 py-1.5 text-sm font-medium transition ${
                      isActive
                        ? 'bg-emerald-500/15 text-emerald-300 ring-1 ring-emerald-500/30'
                        : 'text-slate-400 hover:bg-slate-900 hover:text-slate-200'
                    }`
                  }
                >
                  <Icon className="h-4 w-4" />
                  {label}
                </NavLink>
              ))}
            </nav>
          </div>

          <div className="flex items-center gap-3">
            <Link
              to="/profile"
              className="flex items-center gap-2 rounded-xl px-2.5 py-1.5 text-right transition hover:bg-slate-900"
              title="View and edit profile"
            >
              <div className="hidden sm:block">
                <p className="text-sm font-medium text-slate-200">{user?.fullName}</p>
                <p className="text-xs text-slate-400">{user?.role}</p>
              </div>
              <UserCircle2 className="h-5 w-5 text-emerald-400 sm:hidden" />
            </Link>
            <button onClick={handleLogout} className="lx-btn-secondary !px-3 !py-2">
              <LogOut className="h-4 w-4" />
              <span className="hidden sm:inline">Sign Out</span>
            </button>
          </div>
        </div>
      </header>

      <main className="mx-auto w-full max-w-7xl flex-1 px-4 py-6 sm:px-6">{children}</main>
      <Footer />
    </div>
  );
}
