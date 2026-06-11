package v1

import "github.com/gogf/gf/v2/frame/g"

type UsersReq struct {
	g.Meta `path:"/admin/api/users" method:"get" tags:"Admin" summary:"用户列表"`
	Page   int `json:"page" d:"1"`
	Size   int `json:"size" d:"10"`
}

type UsersRes struct {
	List  interface{} `json:"list"`
	Total int         `json:"total"`
}

type UserDetailReq struct {
	g.Meta `path:"/admin/api/users/{id}" method:"get" tags:"Admin" summary:"用户详情"`
	Id     int64 `json:"id" in:"path"`
}

type UserDetailRes struct {
	User      interface{} `json:"user"`
	ChatCount int         `json:"chat_count"`
	Memory    interface{} `json:"memory"`
}

type UpdateUserStatusReq struct {
	g.Meta `path:"/admin/api/users/{id}/status" method:"put" tags:"Admin" summary:"更新用户状态"`
	Id     int64 `json:"id" in:"path"`
	Status int   `json:"status" v:"in:0,1#状态值错误"`
}

type UpdateUserStatusRes struct{}

type DeleteUserReq struct {
	g.Meta `path:"/admin/api/users/{id}" method:"delete" tags:"Admin" summary:"删除用户"`
	Id     int64 `json:"id" in:"path"`
}

type DeleteUserRes struct{}

type ConversationsReq struct {
	g.Meta  `path:"/admin/api/conversations" method:"get" tags:"Admin" summary:"对话列表"`
	Page    int    `json:"page" d:"1"`
	Size    int    `json:"size" d:"20"`
	UserId  int64  `json:"userId"`
	Keyword string `json:"keyword"`
}

type ConversationsRes struct {
	List  interface{} `json:"list"`
	Total int         `json:"total"`
}

type StatsOverviewReq struct {
	g.Meta `path:"/admin/api/stats/overview" method:"get" tags:"Admin" summary:"概览统计"`
}

type StatsOverviewRes struct {
	UserCount      int `json:"userCount"`
	ChatCount      int `json:"chatCount"`
	ActiveToday    int `json:"activeToday"`
	CharacterCount int `json:"characterCount"`
}
