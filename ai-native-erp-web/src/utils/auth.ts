/** 当前登录用户与权限缓存（前端菜单/按钮按此控制）。 */
export interface CurrentUser {
  user_id: string;
  username: string;
  real_name: string;
  role_code: string;
  role_id: string;
  data_scope: 'self' | 'dept' | 'all';
  dept: string;
}

export interface AuthState {
  user: CurrentUser;
  permissions: string[];
  is_admin: boolean;
}

let state: AuthState | null = null;

export function setAuth(s: AuthState | null): void {
  state = s;
}

export function getAuth(): AuthState | null {
  return state;
}

/** 是否拥有权限码；admin 全部放行。 */
export function can(code: string): boolean {
  if (!state) return true; // 未加载时先放行，避免闪烁
  if (state.is_admin) return true;
  return state.permissions.includes(code);
}

/** 是否拥有某个资源的任一动作权限（用于菜单显隐）。 */
export function canAny(resource: string): boolean {
  if (!state) return true;
  if (state.is_admin) return true;
  return state.permissions.some((p) => p.startsWith(resource + ':'));
}
