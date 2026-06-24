package v1

import "github.com/gogf/gf/v2/frame/g"

// === 移动端认证接口 ===

type SendCodeReq struct {
	g.Meta `path:"/api/mobile/auth/send-code" method:"post" tags:"MobileAuth" summary:"发送邮箱验证码"`
	Email  string `json:"email" v:"required|email#邮箱不能为空|邮箱格式错误"`
}

type SendCodeRes struct {
	Ok bool `json:"ok"`
}

type MobileLoginReq struct {
	g.Meta `path:"/api/mobile/auth/login" method:"post" tags:"MobileAuth" summary:"邮箱验证码登录"`
	Email  string `json:"email" v:"required|email#邮箱不能为空|邮箱格式错误"`
	Code   string `json:"code" v:"required|min-length:6#验证码不能为空|验证码为6位"`
}

type MobileLoginRes struct {
	Token    string `json:"token"`
	ExpireAt int64  `json:"expireAt"`
}

type MobileLogoutReq struct {
	g.Meta `path:"/api/mobile/auth/logout" method:"post" tags:"MobileAuth" summary:"移动端登出"`
}

type MobileLogoutRes struct{}

// === 管理端认证接口（保留兼容） ===

type AdminLoginReq struct {
	g.Meta   `path:"/admin/api/auth/login" method:"post" tags:"AdminAuth" summary:"管理员登录"`
	Username string `json:"username" v:"required#用户名不能为空"`
	Password string `json:"password" v:"required#密码不能为空"`
}

type AdminLoginRes struct {
	Token    string      `json:"token"`
	ExpireAt int64       `json:"expireAt"`
	User     interface{} `json:"user"`
}

type AdminLogoutReq struct {
	g.Meta `path:"/admin/api/auth/logout" method:"post" tags:"AdminAuth" summary:"管理员登出"`
}

type AdminLogoutRes struct{}
