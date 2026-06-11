import request from './request'

export function getCharacters() {
  return request({ url: '/admin/api/characters', method: 'get' })
}

export function createCharacter(data) {
  return request({ url: '/admin/api/characters', method: 'post', data })
}

export function updateCharacter(id, data) {
  return request({ url: `/admin/api/characters/${id}`, method: 'put', data })
}

export function deleteCharacter(id) {
  return request({ url: `/admin/api/characters/${id}`, method: 'delete' })
}
