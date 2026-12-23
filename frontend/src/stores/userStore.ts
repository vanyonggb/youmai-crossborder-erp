import { defineStore } from 'pinia'
import http from '../api/http'

const TOKEN_KEY = 'youmai_jwt_token'
const USER_KEY = 'youmai_user_ctx'

export interface UserContext {
  tenantId: number
  userId: number
  username: string
  nickname: string
  roleCode: 'ADMIN' | 'OPS' | 'CS' | 'FINANCE' | string
  roleName: string
  allShops: boolean
  authorizedShopIds: number[]
  permissions: string[]
}

function readCachedUser(): UserContext | null {
  try {
    const raw = localStorage.getItem(USER_KEY)
    return raw ? JSON.parse(raw) : null
  } catch {
    return null
  }
}

export const useUserStore = defineStore('user', {
  state: () => ({
    token: localStorage.getItem(TOKEN_KEY) || '',
    currentUser: readCachedUser() as UserContext | null,
    demoUsers: [] as UserContext[],
    switchVersion: 0
  }),
  getters: {
    isLoggedIn: (state) => Boolean(state.token),
    roleCode: (state) => state.currentUser?.roleCode || '',
    roleName: (state) => state.currentUser?.roleName || '未登录',
    shopScopeText: (state) => {
      if (!state.currentUser) return '未授权'
      if (state.currentUser.allShops || state.currentUser.roleCode === 'ADMIN') {
        return '全店铺 (101/102/103)'
      }
      const ids = state.currentUser.authorizedShopIds || []
      return ids.length ? `授权店铺 [${ids.join(', ')}]` : '无授权店铺'
    }
  },
  actions: {
    hasPermission(perm: string): boolean {
      if (!this.currentUser) return false
      if (this.currentUser.roleCode === 'ADMIN') return true
      return (this.currentUser.permissions || []).includes(perm)
    },
    setAuth(token: string, user: UserContext) {
      this.token = token
      this.currentUser = user
      localStorage.setItem(TOKEN_KEY, token)
      localStorage.setItem(USER_KEY, JSON.stringify(user))
      this.switchVersion++
    },
    async loadDemoUsers() {
      this.demoUsers = await http.get<UserContext[]>('/auth/demo-users')
    },
    async fetchMe() {
      if (!this.token) return null
      try {
        const me = await http.get<UserContext>('/auth/me')
        this.currentUser = me
        localStorage.setItem(USER_KEY, JSON.stringify(me))
        return me
      } catch {
        this.logout()
        return null
      }
    },
    async login(username: string, password: string) {
      const res = await http.post<{ token: string; user: UserContext }>('/auth/login', {
        username,
        password
      })
      this.setAuth(res.token, res.user)
      return res.user
    },
    async register(payload: {
      username: string
      password: string
      nickname: string
      roleCode: string
      shopIds: number[]
    }) {
      const res = await http.post<{ token: string; user: UserContext }>('/auth/register', payload)
      this.setAuth(res.token, res.user)
      return res.user
    },
    async quickSwitchDemoUser(username: string) {
      return await this.login(username, '123456')
    },
    logout() {
      this.token = ''
      this.currentUser = null
      localStorage.removeItem(TOKEN_KEY)
      localStorage.removeItem(USER_KEY)
      this.switchVersion++
    }
  }
})
