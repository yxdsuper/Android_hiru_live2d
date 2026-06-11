import request from './request'

export function login(username, password) {
  return request({
    url: '/api/v1/auth/login',
    method: 'post',
    data: {
      username,
      password
    }
  })
}

export function logout() {
  return request({
    url: '/api/v1/auth/logout',
    method: 'post'
  })
}
