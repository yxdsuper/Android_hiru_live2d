import request from './request'

export function getConversations(params) {
  return request({
    url: '/admin/api/conversations',
    method: 'get',
    params
  })
}
