import request from './request'

function getOverview() {
  return request({
    url: '/admin/api/stats/overview',
    method: 'get'
  })
}

export { getOverview }
export default { getOverview }
