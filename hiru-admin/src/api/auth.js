import request from './request'

function login(username, password) {
  return request({
    url: '/admin/api/auth/login',
    method: 'post',
    data: {
      username,
      password
    }
  })
}

function logout() {
  return request({
    url: '/admin/api/auth/logout',
    method: 'post'
  })
}

export { login, logout }
export default { login, logout }
