import { createContext, useCallback, useContext, useEffect, useRef, useState } from 'react';
import { api, refreshAccessToken, setAccessToken, setOnUnauthorized } from '../lib/api';

const AuthContext = createContext(null);

export function AuthProvider({ children }) {
  const [user, setUser] = useState(null);
  const [bootstrapping, setBootstrapping] = useState(true);
  const bootstrapPromiseRef = useRef(null);

  const clearSession = useCallback(() => {
    setAccessToken(null);
    setUser(null);
  }, []);

  useEffect(() => {
    setOnUnauthorized(clearSession);
  }, [clearSession]);

  useEffect(() => {
    let active = true;
    // Reuse a single promise across React StrictMode dev remounts so we never send
    // two refresh requests with the same rotating HttpOnly cookie (ADR-006).
    if (!bootstrapPromiseRef.current) {
      bootstrapPromiseRef.current = refreshAccessToken();
    }
    bootstrapPromiseRef.current
      .then((data) => {
        if (!active) return;
        setUser({
          userId: data.userId,
          fullName: data.fullName,
          email: data.email,
          role: data.role,
          walletCode: data.walletCode,
        });
      })
      .catch(() => {
        if (!active) return;
        clearSession();
      })
      .finally(() => {
        if (active) setBootstrapping(false);
      });
    return () => {
      active = false;
    };
  }, [clearSession]);

  const applyAuthResponse = useCallback((data) => {
    setAccessToken(data.accessToken);
    setUser({
      userId: data.userId,
      fullName: data.fullName,
      email: data.email,
      role: data.role,
      walletCode: data.walletCode,
    });
    return data;
  }, []);

  const login = useCallback(
    async (email, password) => {
      const res = await api.post('/auth/login', { email, password });
      return applyAuthResponse(res.data);
    },
    [applyAuthResponse]
  );

  const register = useCallback(
    async (payload) => {
      const res = await api.post('/auth/register', payload);
      return applyAuthResponse(res.data);
    },
    [applyAuthResponse]
  );

  const updateFullName = useCallback((fullName) => {
    setUser((prev) => (prev ? { ...prev, fullName } : prev));
  }, []);

  const logout = useCallback(async () => {
    try {
      await api.post('/auth/logout');
    } finally {
      clearSession();
    }
  }, [clearSession]);

  return (
    <AuthContext.Provider value={{ user, bootstrapping, login, register, logout, updateFullName }}>
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error('useAuth must be used inside AuthProvider');
  }
  return ctx;
}
