package v1

import "github.com/gogf/gf/v2/frame/g"

type RegisterReq struct {
	g.Meta   `path:"/api/v1/auth/register" method:"post" tags:"Auth" summary:"用户注册"`
	Username string `json:"username" v:"required#用户名不能为空"`
	Email    string `json:"email" v:"required|email#邮箱不能为空|邮箱格式错误"`
	Password string `json:"password" v:"required|length:6,64#密码不能为空|密码长度必须为6到64位"`
}

type RegisterRes struct {
	Id int64 `json:"id"`
}

type LoginReq struct {
	g.Meta   `path:"/api/v1/auth/login" method:"post" tags:"Auth" summary:"用户登录"`
	Username string `json:"username" v:"required#用户名不能为空"`
	Password string `json:"password" v:"required#密码不能为空"`
}

type LoginRes struct {
	Token string      `json:"token"`
	User  interface{} `json:"user"`
}

type LogoutReq struct {
	g.Meta `path:"/api/v1/auth/logout" method:"post" tags:"Auth" summary:"用户登出"`
}

type LogoutRes struct{}
