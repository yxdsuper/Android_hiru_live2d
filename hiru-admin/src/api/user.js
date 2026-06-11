import request from './request'

export function getUsers(params) {
  return request({
    url: '/admin/api/users',
    method: 'get',
    params
  })
}

export function deleteUser(id) {
  return request({
    url: `/admin/api/users/${id}`,
    method: 'delete'
  })
}

export function updateUserStatus(id, status) {
  return request({
    url: `/admin/api/users/${id}/status`,
    method: 'put',
    data: { status }
  })
}
