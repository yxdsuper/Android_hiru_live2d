import request from './request'

export function getOverview() {
  return request({
    url: '/admin/api/stats/overview',
    method: 'get'
  })
}
