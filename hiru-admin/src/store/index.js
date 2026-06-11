import { defineStore } from 'pinia'

export const useStore = defineStore('main', {
  state: () => ({
    token: localStorage.getItem('token') || '',
    user: null
  }),
  actions: {
    setToken(token) {
      this.token = token
      localStorage.setItem('token', token)
    },
    logout() {
      this.token = ''
      localStorage.removeItem('token')
      this.user = null
    }
  },
  getters: {
    isLoggedIn: state => !!state.token
  }
})
