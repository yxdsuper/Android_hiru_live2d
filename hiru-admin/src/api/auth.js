import request from './request'

function login(username, password) {
  return request({
    url: '/api/v1/auth/login',
    method: 'post',
    data: {
      username,
      password
    }
  })
}

function logout() {
  return request({
    url: '/api/v1/auth/logout',
    method: 'post'
  })
}

export { login, logout }
export default { login, logout }
